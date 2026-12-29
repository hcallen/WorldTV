import test from 'node:test';
import assert from 'node:assert/strict';
import {runInNewContext} from 'node:vm';
import {fakePage, page, settled} from './fake-page.mjs';

/** What a TV answers, by path, in the page's own language: another one would make it load again. */
const said = {'/worldtv/settings.json': {rev: 1, lang: 'en', tv: {name: 'Den', model: 'TV'}, sections: []}, '/worldtv/channels.json': {rev: 1, tv: [], radio: []}};

test('the page asks for the TV\'s code, and shows Stats once it is right', async () => {
    let known = false, status = 401;
    const asked = [];
    const {$, document} = fakePage({hash: '#stats', fetch: async (path, options) => {
        asked.push(path);
        if (path === '/worldtv/unlock') {
            const {code} = JSON.parse(options.body);
            if (code === '123456') known = true;
            return {ok: known, status: known ? 200 : status};
        }
        return known ? {ok: true, status: 200, text: async () => '1 1', json: async () => ({})} : {ok: false, status: 401};
    }});
    const locked = () => document.body.classList.contains('locked');
    await settled();
    assert.ok(locked());
    assert.ok(!document.body.classList.contains('off'), 'it says the TV is gone');
    const enter = async code => { $('code').value = code; await $('unlock').onclick(); await settled(); };
    await enter('000000');
    assert.match($('lockMsg').textContent, /^That code isn't right/);
    status = 429;
    await enter('000000');
    assert.match($('lockMsg').textContent, /^Too many wrong codes/);
    assert.ok(locked());
    asked.length = 0;
    await enter('123 456');
    assert.ok(!locked());
    assert.ok(asked.includes('/worldtv/stats.json'), 'Stats stay empty');
    assert.ok(asked.includes('/worldtv/settings.json'), 'the settings stay empty');
});

test('turned off on the TV, an open page is loaded again for what the TV says then, but not under a link typed', async () => {
    let on = true;
    const {$, log} = fakePage({fetch: async path => on ? {ok: true, status: 200, text: async () => '1 1', json: async () => said[path]} : {ok: false, status: 404}});
    await settled();
    assert.equal(log.reloaded, 0);
    on = false;
    $('link').value = 'http://a';
    await $('now').onclick();
    assert.equal(log.reloaded, 0);
    assert.match(page.split('<script>')[0], /Make sure the companion website is turned on in the TV's settings/); // what it shows meanwhile
    $('link').value = '';
    await $('now').onclick();
    assert.equal(log.reloaded, 1);
});

test('a page that lost the TV and is asked for the code is loaded anew once it is entered', async () => {
    let answer = 'gone';
    const {$, document, log} = fakePage({fetch: async path => {
        if (answer === 'gone') throw new Error();
        if (path === '/worldtv/unlock') answer = 'known';
        return answer === 'known' ? {ok: true, status: 200, text: async () => '1 1', json: async () => said[path]} : {ok: false, status: 401};
    }});
    await settled();
    assert.ok(document.body.classList.contains('off'));
    answer = 'locked';
    await $('now').onclick();
    assert.ok(document.body.classList.contains('locked'));
    assert.equal(log.reloaded, 0);
    $('code').value = '123456';
    await $('unlock').onclick();
    await settled();
    assert.equal(log.reloaded, 1);
});

/** The script of the page that says the website is off, out of the Java texts it is put together from. */
const offScript = () => page.slice(page.indexOf('OFF_TEMPLATE')).match(/<script>([\s\S]*?)<\/script>/)[1].replace(/"(?:\s*\/\/[^\n]*)?\s*\+\s*"/g, '');

test('the page that says the website is off looks again, also after the TV was gone for a while', async () => {
    let tick, reloaded = 0, answer = 404;
    const look = {};
    runInNewContext(offScript(), {setInterval(f) { tick = f; }, setTimeout, clearTimeout, AbortController, document: {hidden: false, addEventListener(on, f) { look[on] = f; }}, location: {reload() { reloaded++; }},
        fetch: async () => { if (!answer) throw new Error(); return {status: answer}; }});
    await tick();
    answer = 0;
    await tick();
    assert.equal(reloaded, 0);
    answer = 500; // it isn't well: not the page that is waited for
    await tick();
    assert.equal(reloaded, 0);
    answer = 401;
    await look.visibilitychange(); // back in front: at once, not at the next look
    assert.equal(reloaded, 1);
});

// Owner, 2026-12-29: "make sure web browsers won't try to save the code". A password field, or a form that is sent,
// makes them offer to; password managers have marks of their own (1Password, LastPass, Bitwarden, Dashlane).
test('neither a browser nor a password manager is asked to save the code', () => {
    const html = page.slice(0, page.indexOf('<script>')), [input] = html.match(/<input id='code'[^>]*>/);
    for (const mark of ["type='text'", "autocomplete='off'", "spellcheck='false'", 'data-1p-ignore', "data-lpignore='true'", 'data-bwignore', "data-form-type='other'"]) {
        assert.ok(input.includes(mark), mark + ' is missing: ' + input);
    }
    assert.ok(!/ name=/.test(input), 'a name to remember it by');
    assert.ok(!html.includes('<form'), 'a form');
});

// Found by the review of 2026-12-29: maxlength cut a code pasted as "123 456" to five digits before its space was left out.
test('a code pasted with spaces keeps all its digits, and one that is not whole is not sent', async () => {
    const sent = [];
    const {$} = fakePage({fetch: async (path, options) => {
        if (path === '/worldtv/unlock') sent.push(JSON.parse(options.body).code);
        return {ok: false, status: 401};
    }});
    await settled();
    assert.ok(!/<input id='code'[^>]*maxlength/.test(page), 'the box cuts what is pasted');
    for (const [typed, stays] of [['123 456', '123456'], [' 12-34 ', '1234'], ['1234567', '123456'], ['12a', '12']]) {
        $('code').value = typed;
        $('code').oninput();
        assert.equal($('code').value, stays);
    }
    $('code').value = '12345';
    await $('unlock').onclick();
    assert.deepEqual(sent, []);
    assert.match($('lockMsg').textContent, /^That code isn't right/);
    assert.equal($('code').value, '12345', 'it can be finished');
    $('code').value = '123 456';
    await $('unlock').onclick();
    assert.deepEqual(sent, ['123456']);
});

// Found by the review of 2026-12-29: a request every five seconds, however many still waited for a TV that is gone.
test('the page that says the website is off has one request on its way, and gives up on one that is not answered', async () => {
    let tick, giveUp, reloaded = 0, status = 0;
    const asked = [];
    runInNewContext(offScript(), {setInterval(f) { tick = f; }, setTimeout(f) { giveUp = f; return 1; }, clearTimeout() {}, AbortController,
        document: {hidden: false, addEventListener() {}}, location: {reload() { reloaded++; }},
        fetch: (path, {signal}) => {
            asked.push(path);
            return status ? Promise.resolve({status, ok: status === 200}) : new Promise((done, fail) => signal.addEventListener('abort', () => fail(new Error())));
        }});
    const first = tick();
    for (let i = 0; i < 11; i++) tick();
    assert.equal(asked.length, 1);
    giveUp();
    await first;
    status = 200;
    await tick();
    assert.equal(asked.length, 2);
    assert.equal(reloaded, 1);
});

// Found by the review of 2026-12-29: Stats and Diagnostics were asked for right before the page was loaded anew.
test('a page that is loaded anew after the code asks for Stats only then', async () => {
    for (const draft of [false, true]) for (const elsewhere of [false, true]) {
        let answer = 'gone';
        const asked = [];
        const {$, document, log} = fakePage({hash: '#stats', fetch: async path => {
            asked.push(path);
            if (answer === 'gone') throw new Error();
            if (path === '/worldtv/unlock') answer = 'known';
            return answer === 'known' ? {ok: true, status: 200, text: async () => '1 1', json: async () => said[path] || {}} : {ok: false, status: 401};
        }});
        await settled();
        answer = 'locked';
        await $('now').onclick();
        assert.ok(document.body.classList.contains('locked'));
        if (draft) $('link').value = 'http://a';
        asked.length = 0;
        if (elsewhere) { // the code was turned off on the TV meanwhile
            answer = 'known';
            await $('now').onclick();
        } else {
            $('code').value = '123456';
            await $('unlock').onclick();
        }
        await settled();
        assert.equal(log.reloaded, draft ? 0 : 1);
        assert.equal(asked.filter(path => path === '/worldtv/stats.json').length, draft ? 1 : 0, 'Stats asked for');
        if (draft) assert.ok(!document.body.classList.contains('locked') && !document.body.classList.contains('off'), 'it is not let in');
    }
});

// Found by the review of 2026-12-29: the answer to a look from before the code locked the page again.
test('an answer from before the code does not lock the page again', async () => {
    let known = false, late = null, hold = false;
    const asked = [];
    const {$, document} = fakePage({hash: '#stats', fetch: async path => {
        asked.push(path);
        if (path === '/worldtv/unlock') known = true;
        else if (hold) {
            hold = false;
            return new Promise(done => late = () => done({ok: false, status: 401}));
        }
        return known ? {ok: true, status: 200, text: async () => '1 1', json: async () => said[path] || {}} : {ok: false, status: 401};
    }});
    await settled();
    hold = true;
    $('now').onclick(); // a look that isn't answered yet
    asked.length = 0;
    $('code').value = '123456';
    await $('unlock').onclick();
    await settled();
    assert.ok(asked.includes('/worldtv/settings.json'), 'the settings are fetched at once');
    late();
    await settled();
    assert.ok(!document.body.classList.contains('locked') && !document.body.classList.contains('off'));
    assert.equal(asked.filter(path => path === '/worldtv/stats.json').length, 1);
});

// Found by the review of 2026-12-29: Stats were asked for right before the page was loaded anew here too.
test('a code sent while the TV was thought gone loads the page anew before Stats', async () => {
    for (const draft of [false, true]) {
        let answer = 'locked';
        const asked = [];
        const {$, document, log} = fakePage({hash: '#stats', fetch: async path => {
            asked.push(path);
            if (path === '/worldtv/unlock') answer = 'known';
            if (answer === 'gone') throw new Error();
            return answer === 'known' ? {ok: true, status: 200, text: async () => '1 1', json: async () => said[path] || {}} : {ok: false, status: 401};
        }});
        await settled();
        answer = 'gone';
        await $('now').onclick();
        assert.ok(document.body.classList.contains('off') && document.body.classList.contains('locked'));
        if (draft) $('link').value = 'http://a';
        asked.length = 0;
        $('code').value = '123456';
        await $('unlock').onclick();
        assert.ok(draft === !document.body.classList.contains('off'));
        await settled();
        assert.equal(log.reloaded > 0, !draft);
        assert.equal(asked.filter(path => path === '/worldtv/stats.json').length, draft ? 1 : 0);
    }
});

test('a code sent when the website was just turned off is not called wrong, and one that is not answered is given up on', async () => {
    let status = 401;
    const {$, log, globals} = fakePage({fetch: async (path, {signal}) => status ? {ok: false, status}
        : new Promise((done, fail) => signal.addEventListener('abort', () => fail(new Error())))});
    await settled();
    status = 0;
    globals.setTimeout = f => { setImmediate(f); return 1; }; // its time is over at once
    $('code').value = '123456';
    await $('unlock').onclick();
    assert.ok(!$('unlock').disabled);
    assert.notEqual($('lockMsg').textContent, '');
    assert.ok(!/isn't right/.test($('lockMsg').textContent));
    globals.setTimeout = setTimeout;
    status = 404;
    await $('unlock').onclick();
    assert.ok(!/isn't right/.test($('lockMsg').textContent));
    assert.ok(log.reloaded > 0, 'the TV says what to do');
});
