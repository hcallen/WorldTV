import test from 'node:test';
import assert from 'node:assert/strict';
import {fakePage, page, settled} from './fake-page.mjs';

/** A TV with something of its own in every part of the page; each reads "secret" somewhere. */
const rows = now => [{type: 'choice', id: 'keepSessions', title: 'Session logs to keep', desc: '', now, value: 'secret', options: [['0', 'Off'], ['5', '5'], ['10', '10']]}];
const parts = {
    '/worldtv/settings.json': () => ({rev: 1, lang: 'en', tv: {name: 'secret TV', model: 'secret model', ip: '192.0.2.7'}, sections: [{icon: 'x', title: 'History', rows: rows('5')}]}),
    '/worldtv/channels.json': () => ({rev: 1, tv: [{key: 'k', name: 'secret channel', about: 'secret.example'}], radio: []}),
    '/worldtv/diagnostics.json': () => ({system: 'secret system', sessions: [{start: 1, end: 2, events: 'secret event', crashes: 0, exits: []}], crashes: [{time: 1, headline: 'secret crash', text: 'secret'}]}),
    '/worldtv/sync/find': () => ({name: 'secret TV', peers: [{id: 'p', name: 'secret peer', model: 'm', groups: 1, address: '192.0.2.8'}]}),
    '/worldtv/unlock': () => ({ok: true})
};
const LISTS = ['mine', 'setRows', 'peers', 'sessions', 'crashes', 'system', 'tvName', 'tvModel', 'setTitle', 'statsRows', 'syncMsg', 'addMsg', 'setMsg'];

/** @param tv known: whether it answers this browser; held: paths whose answers wait until let go of */
function open(tv, hash) {
    tv.asked = [];
    tv.waiting = [];
    return fakePage({hash, fetch: async path => {
        tv.asked.push(path);
        const known = tv.known || path === '/worldtv/unlock';
        if (path === '/worldtv/unlock') tv.known = true;
        if (tv.held?.includes(path)) await new Promise(go => tv.waiting.push(go));
        return known ? {ok: true, status: 200, text: async () => tv.status || '1 1', json: async () => parts[path]?.() ?? {}} : {ok: false, status: 401};
    }});
}
const text = $ => LISTS.map(id => $(id).textContent + $(id).all().map(e => Object.values(e.attributes).join()).join()).join('\n');
const enter = async $ => { $('code').value = '123456'; await $('unlock').onclick(); await settled(); };

test('locked, the page keeps nothing the TV told it, and shows all of it again after the code', async () => {
    const tv = {known: true};
    const {$, document, globals} = open(tv, '#settings-0');
    await settled();
    await globals.load();
    await globals.findTvs();
    await settled();
    for (const id of ['mine', 'setRows', 'peers', 'sessions', 'crashes', 'system', 'tvName']) assert.match($(id).textContent, /secret/, id);
    assert.match(document.title, /secret/);
    $('link').value = 'http://typed.example/a';
    $('name').value = 'Typed';
    tv.known = false;
    await $('now').onclick();
    await settled();
    assert.ok(document.body.classList.contains('locked'));
    assert.equal(document.title, 'WorldTV');
    assert.equal(text($).trim(), '');
    assert.ok($('diag').hidden);
    assert.equal(document.activeElement, $('code'));
    assert.equal($('link').value + $('name').value, 'http://typed.example/aTyped', 'what was typed is lost');

    await enter($);
    assert.ok(!document.body.classList.contains('locked'));
    assert.equal(document.title, 'WorldTV · secret TV');
    for (const id of ['mine', 'setRows', 'tvName', 'tvModel']) assert.match($(id).textContent, /secret/, id + ' stays empty');
    assert.equal($('setTitle').textContent, 'History');
    assert.equal($('link').value + $('name').value, 'http://typed.example/aTyped');
});

// Out of sight, a part can't be reached by the Tab key or read by a screen reader either; the lock isn't inside it.
test('behind the lock nothing can be reached', () => {
    assert.ok(page.includes('body.locked .app{visibility:hidden}'));
    const html = page.slice(page.indexOf("<div class='app'>"), page.indexOf('<script>'));
    assert.ok(html.indexOf("id='lock'") > html.indexOf('</main></div>') && html.indexOf('</main></div>') > 0);
});

test('an answer from before the lock is not shown, neither behind it nor after the code', async () => {
    const late = ['/worldtv/channels.json', '/worldtv/settings.json', '/worldtv/diagnostics.json', '/worldtv/sync/find'];
    for (const after of [false, true]) {
        const tv = {known: true};
        const {$, document, globals} = open(tv, '');
        await settled();
        tv.held = late;
        globals.loadMine();
        globals.loadSettings();
        globals.load();
        globals.findTvs();
        await settled();
        assert.equal(tv.waiting.length, 4);
        const go = tv.waiting;
        tv.held = [];
        tv.known = false;
        await $('now').onclick();
        if (after) await enter($);
        const before = text($), title = document.title;
        for (const f of go) f();
        await settled();
        assert.equal(text($), before);
        assert.equal(document.title, title);
        assert.equal(document.body.classList.contains('locked'), !after);
        if (!after) assert.equal(before.trim(), '');
    }
});

test('a refusal or a lost answer from before the lock neither locks the page again nor says anything', async () => {
    for (const lost of [false, true]) {
        let known = true, hold = null;
        const {$, document, globals} = fakePage({fetch: async path => {
            if (path === '/worldtv/unlock') known = true;
            if (path === '/worldtv/channels.json' && hold === true) return new Promise((done, fail) => { hold = () => lost ? fail(new Error()) : done({ok: false, status: 401}); });
            return known ? {ok: true, status: 200, text: async () => '1 1', json: async () => parts[path]?.() ?? {}} : {ok: false, status: 401};
        }});
        await settled();
        hold = true;
        globals.loadMine();
        await settled();
        const go = hold;
        known = false;
        hold = null;
        await $('now').onclick();
        await enter($);
        go();
        await settled();
        assert.ok(!document.body.classList.contains('locked'));
        assert.equal($('addMsg').textContent, '');
        assert.match($('mine').textContent, /secret channel/);
    }
});

test('Stats still on their way when the page is locked are asked for again after the code', async () => {
    const tv = {known: true, held: ['/worldtv/stats.json']};
    const {$} = open(tv, '#stats');
    await settled();
    tv.known = false;
    await $('now').onclick();
    tv.asked.length = 0;
    await enter($);
    assert.ok(tv.asked.includes('/worldtv/stats.json'));
});

// Finding 7 of the whole release review of 2026-12-29: logging looked Off while the TV still kept five.
test('a change that failed is not left on the screen, and the settings are asked for until they come', async () => {
    let fails = false, asked = 0;
    const {$, globals} = fakePage({hash: '#settings-0', fetch: async path => {
        if (path === '/worldtv/settings.json') asked++;
        if (fails && path !== '/worldtv/status') return {ok: false, status: 500};
        return {ok: true, status: 200, text: async () => '1 1', json: async () => parts[path]?.() ?? {}};
    }});
    await settled();
    const select = () => $('setRows').all().find(e => e.tag === 'select');
    assert.equal(select().value, '5');
    fails = true;
    select().value = '0';
    await select().onchange();
    await settled();
    assert.equal(select().value, '5', 'it looks turned off');
    assert.match($('setMsg').textContent, /did not work/);
    asked = 0;
    await globals.poll();
    assert.equal(asked, 1, 'it is not asked for again');
    fails = false;
    await globals.poll();
    await settled();
    assert.equal(asked, 2);
    assert.equal(select().value, '5');
    await globals.poll();
    assert.equal(asked, 2, 'read once, it is enough');
});

test('a change whose answer was lost shows what the TV has once it is read', async () => {
    let gone = false, now = '5';
    const {$, globals} = fakePage({hash: '#settings-0', fetch: async path => {
        if (path === '/worldtv/settings/set') { now = '0'; gone = true; }
        if (gone && path !== '/worldtv/status') throw new Error();
        return {ok: true, status: 200, text: async () => '1 1', json: async () => path === '/worldtv/settings.json'
            ? {...parts[path](), sections: [{icon: 'x', title: 'History', rows: rows(now)}]} : parts[path]?.() ?? {}};
    }});
    await settled();
    const select = () => $('setRows').all().find(e => e.tag === 'select');
    select().value = '0';
    await select().onchange();
    await settled();
    assert.equal(select().value, '5');
    gone = false;
    await globals.poll();
    await settled();
    assert.equal(select().value, '0');
});
