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
    $('code').value = '1';
    await $('unlock').onclick();
    await settled();
    assert.equal(log.reloaded, 1);
});

test('the page that says the website is off looks again, also after the TV was gone for a while', async () => {
    const source = page.slice(page.indexOf('OFF_TEMPLATE')).match(/<script>([\s\S]*?)<\/script>/)[1].replace(/"\s*\+\s*"/g, '').replace(/^\s*\+\s*"/, '');
    let tick, reloaded = 0, answer = 404;
    runInNewContext(source, {setInterval(f) { tick = f; }, document: {hidden: false}, location: {reload() { reloaded++; }},
        fetch: async () => { if (!answer) throw new Error(); return {status: answer}; }});
    await tick();
    answer = 0;
    await tick();
    assert.equal(reloaded, 0);
    answer = 401;
    await tick();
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
