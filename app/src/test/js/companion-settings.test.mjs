import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {fakePage, script, settled, page} from './fake-page.mjs';

/**
 * A TV that answers as WorldTV does and refuses to change "timeout".
 *
 * @param tv what it has, which a test may change as it goes: section, the first section's name (another menu
 *           language changes it); name, the TV's own name; without, the id of a setting the first section leaves out (as a setting that
 *           the mode in use has no use for); all, whether it has more sections than the first
 */
function tv(tv = {}) {
    const now = {health: 'off', timeout: '15', captions: 'on', bass: 'on', balance: '0', mono: 'off'}, onOff = [['on', 'On'], ['off', 'Off']];
    let rev = 1, was = JSON.stringify(tv);
    const ok = body => ({ok: true, status: 200, json: async () => body});
    const choice = (id, title, options = onOff, more = {}) => ({type: 'choice', id, title, desc: '', options, now: now[id], ...more});
    const notes = {type: 'notes', notes: [['About streams', 'They come from their own servers.']]};
    return async function fetch(path, options = {}) {
        if (was !== JSON.stringify(tv)) {
            was = JSON.stringify(tv);
            rev++;
        }
        if (path === '/worldtv/restore') return tv.slow.then(() => ok({ok: true}));
        if (path === '/worldtv/status') return {ok: true, text: async () => rev + ' 1'};
        if (path === '/worldtv/channels.json') return ok({rev: 1, tv: [], radio: []});
        if (path === '/worldtv/settings/set') {
            const {id, value} = JSON.parse(options.body);
            if (id !== 'timeout') {
                now[id] = value;
                rev++;
            }
            return ok({ok: true});
        }
        const sections = [{icon: '', title: tv.section ?? 'Playback', rows: [
            {type: 'heading', title: 'Streams'},
            choice('health', 'Stream health', onOff, {desc: 'How the stream is doing'}),
            choice('timeout', 'Give up after', [['10', '10 seconds'], ['15', '15 seconds']], tv.beside ? {beside: true} : {}),
            notes,
            choice('captions', 'Captions')].filter(row => row.id !== tv.without || !row.id)}];
        // Rows of the same kinds as the first section's, in the same places.
        if (tv.all) sections.push({icon: '', title: 'Sound', rows: [{type: 'heading', title: 'Speakers'}, choice('bass', 'Bass'),
                choice('balance', 'Balance', [['-1', 'Left'], ['0', 'Middle']]), notes, choice('mono', 'Mono')]},
            // Chosen by itself on the TV: what it is now is none of the choices, and the TV says what it is.
            {icon: '', title: 'Picture', rows: [{type: 'heading', title: 'Quality'},
                {type: 'choice', id: 'quality', title: 'Quality', desc: '', options: [['low', 'Low'], ['high', 'High']], now: 'auto', value: 'Auto (720p)'}]},
            // A row this page can't draw: a choice without its choices.
            {icon: '', title: 'Broken', rows: [{type: 'heading', title: 'Odd'}, choice('bass', 'Bass'), {type: 'choice', id: 'odd', title: 'Odd', desc: ''}]});
        return ok({rev, lang: tv.lang ?? 'en', tv: {name: tv.name ?? 'Living room', model: 'TV', ip: '192.0.2.7'}, sections});
    };
}

/** The ids of the settings on screen, in the order of the page. */
const shown = $ => $('setRows').querySelectorAll('[data-id]').map(c => c.dataset.id);

/** Opens a section as its entry in the menu does. */
function open(browser, n) {
    browser.location.hash = '#settings-' + n;
    browser.show();
}

/** What the box of settings is told its least height is, from now on, in the order it is told. */
function heights(box) {
    const told = [];
    Object.defineProperty(box.style, 'minHeight', {configurable: true, get: () => told.at(-1) ?? '', set: h => told.push(h)});
    return told;
}

// Owner (2026-12-18): turning on Stream health on the website made the page jump up. The whole section was
// emptied and filled again after every change (and the menu's entries with it), so the page was shorter for a
// moment and the browser moved it. Only the row of the setting that changed is made again, in its place.
test('changing a setting makes only its own row again, and nothing scrolls', async () => {
    const {document, log, $} = fakePage({fetch: tv(), hash: '#settings-0'});
    await settled();
    const box = $('setRows'), controls = () => box.querySelectorAll('[data-id]');
    const [health, timeout, captions] = controls();
    assert.deepEqual(controls().map(c => c.dataset.id), ['health', 'timeout', 'captions']);
    assert.equal(health.checked, false);
    const before = {parts: [...box.children], links: $('nav').querySelectorAll('.s'), emptied: box.emptied, ...log};
    assert.equal(before.links.length, 1);

    // The checkbox is ticked, as with a finger.
    health.focus();
    health.checked = true;
    await health.onchange();
    await settled();

    const [healthNow, timeoutNow, captionsNow] = controls();
    assert.equal(box.emptied, before.emptied, 'the section was emptied and filled again');
    assert.ok(box.children.length === before.parts.length && box.children.every((part, i) => part === before.parts[i]), 'the headings and cards were made again');
    // Elements are compared with ===: a failed assert.equal would print the whole page.
    assert.ok(timeoutNow === timeout && captionsNow === captions, 'a setting that did not change was made again');
    assert.equal(healthNow.checked, true);
    assert.ok(healthNow !== health && health.parent.parent === null, 'the row of the setting that changed is still the old one');
    const card = timeout.parent.parent;
    assert.equal(card.className, 'card');
    assert.ok(card.children[0] === healthNow.parent && card.children.length === 2, 'its row is not where it was');
    assert.ok(document.activeElement === healthNow, 'the setting that was changed lost the focus');
    const links = $('nav').querySelectorAll('.s');
    assert.ok(links.length === 1 && links[0] === before.links[0], 'the menu was made again');
    assert.equal(log.scrolledToTop, before.scrolledToTop, 'the page went to the top');
    assert.equal(log.broughtIntoView, before.broughtIntoView, 'the menu was scrolled');

    // What the TV doesn't take is put back as the TV has it, in the control that is there.
    timeout.value = '10';
    await timeout.onchange();
    await settled();
    assert.ok(controls()[1] === timeout, 'a setting the TV refused to change was made again');
    assert.equal(timeout.value, '15');
    assert.equal(box.emptied, before.emptied);
});

// Found while reviewing the fix above (2026-12-18): with only the changed rows made again, a section whose own
// name changed (another menu language on the TV) kept its old name above the settings.
test('a section named anew on the TV shows its new name, above its settings and in the menu', async () => {
    const names = {};
    const {globals: browser, $} = fakePage({fetch: tv(names), hash: '#settings-0'});
    await settled();
    assert.equal($('setTitle').textContent, 'Playback');
    const control = $('setRows').querySelector('[data-id]');

    names.section = 'Lecture';
    await browser.poll();
    await settled();
    assert.equal($('setTitle').textContent, 'Lecture');
    assert.deepEqual($('nav').querySelectorAll('.s').map(link => link.textContent), ['Lecture']);
    assert.ok($('setRows').querySelector('[data-id]') === control, 'the settings, which are as they were, were made again');
});

// The four below were found by an independent review of the fix (2026-12-18).

test('another section takes the place of the one shown, and that one comes back after it', async () => {
    const {globals: browser, $} = fakePage({fetch: tv({all: true}), hash: '#settings-0'});
    await settled();
    assert.deepEqual(shown($), ['health', 'timeout', 'captions']);

    open(browser, 1);
    assert.equal($('setTitle').textContent, 'Sound');
    assert.deepEqual(shown($), ['bass', 'balance', 'mono']);
    assert.equal($('setRows').querySelectorAll('.grp')[0].textContent, 'Speakers');
    assert.deepEqual($('setRows').querySelectorAll('[data-id]').map(c => c.tag === 'select' ? c.value : c.checked), [true, '0', false]);

    open(browser, 0);
    assert.equal($('setTitle').textContent, 'Playback');
    assert.deepEqual(shown($), ['health', 'timeout', 'captions']);
    assert.equal($('setRows').querySelectorAll('.grp')[0].textContent, 'Streams');
});

test('a setting that goes or comes fills the section again, the page no shorter meanwhile', async () => {
    const has = {};
    const {globals: browser, $} = fakePage({fetch: tv(has), hash: '#settings-0'});
    await settled();
    const box = $('setRows');
    box.offsetHeight = 300;
    const told = heights(box);

    has.without = 'timeout';
    await browser.poll();
    await settled();
    assert.deepEqual(shown($), ['health', 'captions']);
    assert.deepEqual(box.children.map(part => part.className), ['grp', 'card', 'card', 'card']);
    assert.deepEqual(box.children.slice(1).map(card => card.children.length), [1, 1, 1], 'Stream health by itself, the notes, Captions');
    assert.deepEqual(told, ['300px', ''], 'the box keeps its height while it is filled, and only then');

    delete has.without;
    await browser.poll();
    await settled();
    assert.deepEqual(shown($), ['health', 'timeout', 'captions']);
    assert.deepEqual(told, ['300px', '', '300px', '']);
});

test('a setting whose value is none of its choices is drawn, with what the TV says it is', async () => {
    const {globals: browser, $} = fakePage({fetch: tv({all: true}), hash: '#settings-0'});
    await settled();
    open(browser, 2);
    assert.deepEqual(shown($), ['quality']);
    assert.ok($('setRows').textContent.includes('Auto (720p)'), $('setRows').textContent);
});

test('a section with a row that cannot be drawn leaves the other sections as they were', async () => {
    const {globals: browser, $} = fakePage({fetch: tv({all: true}), hash: '#settings-0'});
    await settled();
    const box = $('setRows');
    box.offsetHeight = 300;
    const told = heights(box);

    assert.throws(() => open(browser, 3), {name: 'TypeError'}); // the page's own TypeError, not this file's
    assert.deepEqual(told, ['300px', ''], 'the box was left with a height of its own');

    open(browser, 0);
    assert.deepEqual(shown($), ['health', 'timeout', 'captions']);
    assert.equal($('setTitle').textContent, 'Playback');
});

test("the TV's name is drawn when it is another one, not with every setting that changes", async () => {
    const has = {};
    const {globals: browser, document, $} = fakePage({fetch: tv(has), hash: '#settings-0'});
    await settled();
    const name = $('tvName'), draw = name.replaceChildren;
    let drawn = 0;
    name.replaceChildren = function (...parts) {
        drawn++;
        return draw.apply(this, parts);
    };
    assert.ok(name.textContent.endsWith('Living room'), name.textContent);

    const health = $('setRows').querySelector('[data-id]');
    health.checked = true;
    await health.onchange();
    await settled();
    assert.equal($('setRows').querySelector('[data-id]').checked, true);
    assert.equal(drawn, 0, 'the name was drawn again though it is the same');

    has.name = 'Bedroom';
    await browser.poll();
    await settled();
    assert.ok(name.textContent.endsWith('Bedroom'), name.textContent);
    assert.equal(drawn, 1);
    assert.equal(document.title, 'WorldTV · Bedroom');
    assert.equal($('tvModel').textContent, 'TV · 192.0.2.7');
});

// Owner (2026-12-29): the drop-downs were "all different sizes". Few and short choices show beside each other, as on the TV.
test('choices beside each other are radio buttons that follow the TV and keep the focus', async () => {
    const {document, $} = fakePage({fetch: tv({beside: true}), hash: '#settings-0'});
    await settled();
    const radios = () => $('setRows').querySelectorAll('[data-id]').filter(c => c.dataset.id === 'timeout');
    assert.deepEqual(radios().map(b => [b.type, b.value, b.checked]), [['radio', '10', false], ['radio', '15', true]]);
    // The TV refuses this one: the page goes back to what it says.
    const [ten] = radios();
    ten.checked = true;
    ten.focus();
    await ten.onchange();
    await settled();
    assert.deepEqual(radios().map(b => b.checked), [false, true]);
    assert.equal(document.activeElement.dataset.id, 'timeout', 'the focus was lost');
});

// A list of choices keeps the focus after a choice, and the page waited for as long as one had it: it stopped
// following the TV until something else was clicked.
test('the page follows the TV after a choice, and waits only while a list is being picked from', async () => {
    const answer = tv();
    const {globals: browser, document, $} = fakePage({fetch: answer, hash: '#settings-0'});
    await settled();
    const onTv = (id, value) => answer('/worldtv/settings/set', {body: JSON.stringify({id, value})});
    const poll = async () => {
        await browser.poll();
        await settled();
    };
    const control = id => $('setRows').querySelectorAll('[data-id]').find(c => c.dataset.id === id);

    // The list is opened with a finger; meanwhile somebody changes other settings on the TV.
    const timeout = control('timeout');
    timeout.onpointerdown();
    timeout.focus();
    await onTv('health', 'on');
    await poll();
    assert.equal(control('health').checked, false, 'the settings were drawn again while a list was being picked from');

    // Something is chosen. The list keeps the focus, and the page is up to date again.
    timeout.value = '10';
    await timeout.onchange();
    await settled();
    assert.equal(control('health').checked, true);
    assert.ok(document.activeElement === control('timeout'), 'the list lost the focus');
    await onTv('captions', 'off');
    await poll();
    assert.equal(control('captions').checked, false, 'the page no longer follows the TV after a choice');

    // Opened with a key and left without choosing: it waits, then follows again, also with the focus back there.
    control('timeout').focus();
    control('timeout').onkeydown();
    await onTv('captions', 'on');
    await poll();
    assert.equal(control('captions').checked, false, 'the settings were drawn again while a list was being picked from');
    control('timeout').onblur();
    await poll();
    assert.equal(control('captions').checked, true);
});

// Found in the review of 2026-12-28: the page read every playlist file as UTF-8, so an older file's "Télé" lost its
// letters for good. It sends the file's bytes now, a character each, and the TV reads them as it reads a link's.
test('a playlist file is sent as its bytes, for the TV to read', async () => {
    const browser = fakePage().globals;
    const bytes = new Uint8Array(20000);
    for (let i = 0; i < bytes.length; i++) bytes[i] = i % 256;
    const sent = browser.asBytes(bytes);
    assert.equal(sent.length, bytes.length, 'a character for each byte');
    for (const i of [0, 9, 65, 0x80, 0x81, 0xE9, 0xFF, 8191, 8192, 19999]) assert.equal(sent.charCodeAt(i), bytes[i], 'byte ' + i);
    // What is sent for a file chosen is that, not the file read as text.
    let body;
    const {$} = fakePage({fetch: (path, options) => (path === '/worldtv/channels/add' && (body = JSON.parse(options.body)), new Promise(() => {}))});
    choose($('list'), {name: 'old.m3u', size: bytes.length, arrayBuffer: async () => bytes.buffer, text: async () => 'text'});
    $('addFile').onclick();
    await settled();
    assert.equal(body.playlist, sent);
    assert.equal(body.bytes, true);
});

// Owner (2026-12-28): About & updates links to WorldTV's page on GitHub. A TV shows the address; here it is a link.
test('a row that is a link opens its page in a tab of its own, and asks nothing of the TV', () => {
    const asked = [], {globals: browser} = fakePage({fetch: path => (asked.push(path), new Promise(() => {}))});
    const before = asked.length;
    const {node} = browser.rowNode({type: 'link', id: 'GitHub', title: 'WorldTV on GitHub', desc: 'See the source code',
        url: 'https://github.com/hcallen/WorldTV'}, 0);
    const link = node.querySelector('a');
    assert.equal(link.href, 'https://github.com/hcallen/WorldTV');
    assert.equal(link.textContent, 'github.com/hcallen/WorldTV');
    assert.equal(link.target, '_blank');
    assert.match(link.rel, /noreferrer/); // the TV's address isn't told to GitHub
    assert.equal(link.onclick, undefined);
    assert.equal(asked.length, before);
    assert.match(node.textContent, /WorldTV on GitHub.*See the source code/);
});

// Owner (2026-12-29): "I want the fields you update to look like Sidestream's, it's more organized": one row each, what
// it is on the left and its control last, at the right edge, whether that is a switch, a list, a button or a link.
test('every setting is one row with its words first and its control last', () => {
    const {globals: browser} = fakePage({fetch: () => new Promise(() => {})});
    const onOff = [['on', 'On'], ['off', 'Off']], more = [['5', '5'], ['10', '10'], ['20', '20']];
    for (const [tag, row] of [['INPUT', {type: 'choice', options: onOff, now: 'on'}], ['SELECT', {type: 'choice', options: more, now: '5'}],
        ['BUTTON', {type: 'action', value: 'Clear', available: true}], ['BUTTON', {type: 'page', page: '#diagnostics'}], ['A', {type: 'link', url: 'https://example.org'}]]) {
        const {node} = browser.rowNode({id: 'x', title: 'Name', desc: 'What it does', ...row}, 0);
        assert.match(node.className, /^set\b/, tag);
        assert.equal(node.children.length, 2, tag);
        assert.match(node.children[0].textContent, /Name.*What it does/, tag);
        assert.equal(node.children[1].tagName, tag);
        assert.equal(node.children[1].dataset.id, 'x', tag);
        if (tag === 'INPUT') assert.ok(node.tagName === 'LABEL' && node.children[1].className === 'sw' && node.children[1].checked, 'a switch, pressed anywhere on its row');
    }
});

// Owner (2026-12-29): the licenses are a link too, to a page of the TV's own.
test('Read the licenses links to the text on the TV by its name', () => {
    const {globals: browser} = fakePage({fetch: () => new Promise(() => {})});
    const {node} = browser.rowNode({type: 'link', id: 'Read the licenses', title: 'Read the licenses', desc: 'All', url: '/worldtv/licenses'}, 0);
    const link = node.querySelector('a');
    assert.equal(link.href, '/worldtv/licenses');
    assert.equal(link.textContent, '↗');
    assert.equal(link.attributes['aria-labelledby'], 'r0'); // said by its name
});

// Owner (2026-12-29): History & storage has the app's rows. View diagnostics goes to the website's own page.
test("a row about one of the website's pages goes to it, and asks nothing of the TV", () => {
    const asked = [], {globals: browser} = fakePage({fetch: path => (asked.push(path), new Promise(() => {}))});
    const before = asked.length;
    const {node} = browser.rowNode({type: 'page', id: 'View diagnostics', title: 'View diagnostics', desc: 'See them', page: '#diagnostics'}, 0);
    node.querySelector('button').onclick();
    assert.equal(browser.location.hash, '#diagnostics');
    assert.equal(asked.length, before);
    assert.match(node.textContent, /View diagnostics.*See them/);
});

// Owner (2026-12-28): the website is in the TV's menu language. The TV writes the page in it, so another one means the page anew.
test('the page is loaded again when the TV has another menu language, and only then', async () => {
    const names = {}, {globals: browser, log} = fakePage({fetch: tv(names), hash: '#settings-0'});
    await settled();
    names.name = 'Bedroom';
    await browser.loadSettings();
    assert.equal(log.reloaded, 0);
    // Not under a file on its way to the TV.
    names.lang = 'de';
    names.slow = new Promise(done => names.arrived = done);
    const upload = browser.get('/restore', 'backupMsg', {method: 'POST', body: '{}'});
    await browser.loadSettings();
    assert.equal(log.reloaded, 0, 'reloaded while a file was sent');
    names.arrived();
    await upload;
    await browser.loadSettings();
    assert.equal(log.reloaded, 1);
});

test('a text\'s values go where its language wants them', () => {
    const {f} = fakePage().globals;
    assert.equal(f('%d of %d', 2, 5), '2 of 5');
    assert.equal(f('%2$d 次中失败 %1$d 次', 2, 5), '5 次中失败 2 次');
    assert.equal(f('Copy from %s to %s?', '$1 TV', 'B'), 'Copy from $1 TV to B?');
});

/** What a phone's translator does to the page: each text is put in other words, inside elements of its own. */
function translated(document, e) {
    if (e.translate === false) return;
    e.children = e.children.map(c => {
        if (typeof c !== 'string') { translated(document, c); return c; }
        const font = document.createElement('font');
        font.appendChild('«' + c + '»');
        font.parent = e;
        return font;
    });
}

// Owner (2026-12-28): "make sure a phones auto translate doesn't cause any issues".
test('a translated page stays translated, and its settings still work', async () => {
    const {document, $} = fakePage({fetch: tv(), hash: '#settings-0'});
    await settled();
    translated(document, $('setTitle'));
    translated(document, $('setRows'));
    const [health, timeout] = $('setRows').querySelectorAll('[data-id]');
    health.checked = true;
    await health.onchange();
    await settled();
    assert.equal($('setTitle').textContent, '«Playback»', 'the title was written again');
    assert.equal($('setRows').querySelectorAll('[data-id]')[0].checked, true);
    // The TV refuses this one: the choice goes back, by its value and not its words.
    timeout.value = '10';
    await timeout.onchange();
    await settled();
    assert.equal(timeout.value, '15');
});

test('a problem that was translated still goes away once the TV answers', async () => {
    let answers = false;
    const good = tv(), {globals: browser, document, $} = fakePage({fetch: (path, options) =>
        path === '/worldtv/settings.json' && !answers ? Promise.resolve({ok: false, status: 500}) : good(path, options)});
    await settled();
    assert.equal($('setMsg').textContent, "That didn't work.");
    translated(document, $('setMsg'));
    answers = true;
    await browser.poll();
    await settled();
    assert.equal($('setMsg').textContent, '');
});

test('names are left out of a translation', async () => {
    const good = tv(), channels = {rev: 1, tv: [{key: 'a', name: 'Animal Planet', about: 'Animals'}], radio: []};
    const {globals: browser, document, $} = fakePage({fetch: (path, options) => path === '/worldtv/channels.json'
        ? Promise.resolve({ok: true, status: 200, json: async () => channels}) : good(path, options)});
    await settled();
    translated(document, $('mine'));
    assert.match($('mine').textContent, /Animal Planet/);
    assert.doesNotMatch($('mine').textContent, /«Animal Planet»/);
    assert.match($('mine').textContent, /«Animals»/); // the rest is translated
    const top = browser.card('Most watched channels', [['Animal Planet', '2 h']], true);
    translated(document, top);
    assert.match(top.textContent, /«Most watched channels»Animal Planet/);
});

// Owner (2026-12-28): "review the buttons on the website to see if any translations were missed": the browser drew these.
test('the file buttons are the page\'s own, in its language, and name the file chosen', async () => {
    for (const input of page.match(/<input[^>]*type='file'[^>]*>/g)) assert.match(input, / hidden /);
    const {$} = fakePage({fetch: tv()});
    for (const id of ['list', 'file']) {
        let opened = 0;
        $(id).click = () => opened++;
        $(id + '-pick').onclick();
        assert.equal(opened, 1, id);
        $(id).files = [{name: 'animals.m3u'}];
        $(id).onchange();
        assert.equal($(id + '-name').textContent, 'animals.m3u');
        assert.equal($(id + '-name').translate, false);
        $(id).files = [];
        $(id).onchange();
        assert.equal($(id + '-name').textContent, 'No file chosen');
        assert.equal($(id + '-name').translate, true);
    }
    // Added: the picker is empty again, and says so.
    const good = tv(), added = fakePage({fetch: (path, options) => path === '/worldtv/channels/add'
        ? Promise.resolve({ok: true, status: 200, json: async () => ({ok: true, added: 1})}) : good(path, options)}).$;
    const input = added('list');
    input.files = [{name: 'animals.m3u', size: 1, arrayBuffer: async () => new Uint8Array([35]).buffer}];
    Object.defineProperty(input, 'value', {set() { this.files = []; }});
    input.onchange();
    await added('addFile').onclick();
    assert.equal(added('list-name').textContent, 'No file chosen');
});

// Owner (2026-12-29): syncing and backups are in the settings' Backup & sync, and nowhere else.
test('syncing and backups are shown in Backup & sync only, also from an old link', async () => {
    const good = tv(), sections = [{icon: '', title: 'Playback', setup: false, rows: []}, {icon: '', title: 'Backup & sync', setup: true, rows: []}, {icon: '', title: 'History & storage', setup: false, rows: []}];
    const fetch = (path, options) => path === '/worldtv/settings.json'
        ? Promise.resolve({ok: true, status: 200, json: async () => ({rev: 1, lang: 'en', sections})}) : good(path, options);
    assert.doesNotMatch(page, /href='#backup'/);
    for (const [hash, shown, title] of [['#settings-0', false, 'Playback'], ['#settings-1', true, 'Backup & sync'], ['#settings-2', false, 'History & storage'], ['#backup', true, 'Backup & sync']]) {
        const {$} = fakePage({fetch, hash});
        $('setup').hidden = true; // as the page says it
        await settled();
        assert.equal($('t_settings').hidden, false, hash);
        assert.equal($('setTitle').textContent, title);
        assert.equal(!$('setup').hidden, shown, hash);
    }
});

// Found by Codex (2026-12-28): another menu language, or the TV coming back, loaded the page again under what was typed or sent.
test('the page is not loaded again under a draft, a file or something being sent', async () => {
    const names = {}, good = tv(names);
    let there = true;
    const {globals: browser, document, log, $} = fakePage({fetch: (path, options) => there ? good(path, options) : Promise.reject(new Error('gone'))});
    await settled();
    names.lang = 'de';
    for (const [id, field, value, none] of [['link', 'value', 'https://example.org/a.m3u8', ''], ['name', 'value', 'Animals', ''],
        ['list', 'files', [{name: 'animals.m3u'}], []], ['file', 'files', [{name: 'backup.json'}], []]]) {
        $(id)[field] = value;
        await browser.poll();
        assert.equal(log.reloaded, 0, 'another language, with ' + id);
        // The TV goes and comes back: the page goes on, and what was there is still there.
        there = false;
        await browser.poll();
        assert.match(document.body.className, /off/);
        there = true;
        await browser.poll();
        assert.equal(log.reloaded, 0, 'the TV is back, with ' + id);
        assert.doesNotMatch(document.body.className, /off/);
        assert.equal($(id)[field], value);
        $(id)[field] = none;
    }
    await browser.poll();
    assert.equal(log.reloaded, 1, 'once nothing is left to lose');
});

test('nor while a backup is read and sent, and a restored one is no draft any more', async () => {
    const names = {}, good = tv(names), {globals: browser, log, $} = fakePage({fetch: good});
    await settled();
    browser.confirm = () => true;
    let read;
    $('file').files = [{name: 'backup.json', size: 2, text: () => new Promise(done => read = done)}];
    Object.defineProperty($('file'), 'value', {set() { this.files = []; }});
    names.slow = Promise.resolve();
    names.lang = 'de';
    const restoring = $('restore').onclick();
    const files = $('file').files;
    $('file').files = []; // only the reading is left to hold it
    await browser.poll();
    assert.equal(log.reloaded, 0, 'while the file is read');
    $('file').files = files;
    read('{}');
    await restoring;
    assert.equal($('file').files.length, 0);
    await browser.poll();
    assert.equal(log.reloaded, 1);
});

test('nor while a backup is downloaded', async () => {
    const names = {}, good = tv(names);
    let arrives;
    const {globals: browser, log, $} = fakePage({fetch: (path, options) => path === '/worldtv/backup.json'
        ? new Promise(done => arrives = () => done({ok: false, status: 500})) : good(path, options)});
    await settled();
    names.lang = 'de';
    const saving = $('save').onclick();
    await browser.poll();
    assert.equal(log.reloaded, 0, 'while it comes');
    arrives();
    await saving;
    await browser.poll();
    assert.equal(log.reloaded, 1);
});

/** A file input that is emptied by setting its value, as a browser's is, with this file chosen. */
function choose(input, file) {
    input.files = [file];
    if (!Object.getOwnPropertyDescriptor(input, 'value')?.set) Object.defineProperty(input, 'value', {set() { this.files = []; }});
    input.onchange();
}

test('another file or link given while one is being sent stays', async () => {
    const good = tv();
    let answer;
    const {$} = fakePage({fetch: (path, options) => path === '/worldtv/restore' || path === '/worldtv/channels/add'
        ? new Promise(done => answer = () => done({ok: true, status: 200, json: async () => ({ok: true, added: 1})})) : good(path, options)});
    await settled();
    const first = {name: 'first.json', size: 2, text: async () => '{}', arrayBuffer: async () => new ArrayBuffer(2)}, second = {...first, name: 'second.json'};
    for (const [id, button] of [['file', 'restore'], ['list', 'addFile']]) {
        choose($(id), first);
        const sending = $(button).onclick();
        await settled();
        choose($(id), second);
        answer();
        await sending;
        assert.equal($(id).files[0], second, id);
        assert.equal($(id + '-name').textContent, 'second.json');
    }
    $('link').value = 'https://example.org/a.m3u8';
    $('name').value = 'A';
    const adding = $('add').onclick();
    await settled();
    $('link').value = 'https://example.org/b.m3u8';
    $('name').value = 'B';
    answer();
    await adding;
    assert.equal($('link').value, 'https://example.org/b.m3u8');
    assert.equal($('name').value, 'B');
});

// Found by the review of 2026-12-29: reading a large file takes a while, and what was typed or chosen meanwhile was lost or used for it.
test('what is typed, chosen or pressed while a playlist file is read changes nothing about it', async () => {
    const good = tv(), sent = [];
    let read, reads = 0;
    const {$, document} = fakePage({fetch: (path, options) => path === '/worldtv/channels/add'
        ? (sent.push(JSON.parse(options.body)), Promise.resolve({ok: true, status: 200, json: async () => ({ok: true, added: 2})})) : good(path, options)});
    await settled();
    let kind = 'tv';
    document.querySelector = () => ({value: kind});
    choose($('list'), {name: 'a.m3u', size: 2, arrayBuffer: () => (reads++, new Promise(done => read = () => done(new ArrayBuffer(2))))});
    const adding = $('addFile').onclick();
    kind = 'radio';
    $('name').value = 'Animals';
    $('link').value = 'https://example.org/a.m3u8';
    $('addFile').onclick();
    assert.match($('addMsg').textContent, /^Adding/, 'nothing says so while it is read');
    read();
    await adding;
    await settled();
    assert.equal(reads, 1);
    assert.equal(sent.length, 1);
    assert.equal(sent[0].radio, false);
    assert.equal(sent[0].name, '');
    assert.equal($('name').value, 'Animals');
    assert.equal($('link').value, 'https://example.org/a.m3u8');
    assert.ok(!$('addFile').disabled, 'the next file can be added');
});

test('a file that cannot be used is let go of, and holds the page back no longer', async () => {
    for (const [id, button, size, reply] of [['file', 'restore', 2e6], ['list', 'addFile', 2e6], ['file', 'restore', 2, {ok: false, status: 400}],
        ['list', 'addFile', 2, {ok: true, status: 200, json: async () => ({ok: false, error: 'file'})}]]) {
        const names = {}, good = tv(names);
        const {globals: browser, log, $} = fakePage({fetch: (path, options) => /restore|channels.add/.test(path) ? Promise.resolve(reply) : good(path, options)});
        await settled();
        choose($(id), {name: 'big', size, text: async () => '{', arrayBuffer: async () => new ArrayBuffer(2)});
        await $(button).onclick();
        assert.equal($(id).files.length, 0, id);
        assert.notEqual($(id === 'file' ? 'backupMsg' : 'addMsg').textContent, '', 'it says why');
        names.lang = 'de';
        await browser.poll();
        assert.equal(log.reloaded, 1, id);
    }
    // One the browser can't read, and one that is too large only as it is sent.
    const gone = async () => { throw new Error('NotFoundError'); };
    for (const [id, button, msg, file, says] of [['file', 'restore', 'backupMsg', {text: gone}, "Couldn't read that file"],
        ['list', 'addFile', 'addMsg', {arrayBuffer: gone}, "Couldn't read that file"],
        ['list', 'addFile', 'addMsg', {arrayBuffer: async () => new Uint8Array(499990).fill(0xe9).buffer}, 'That file is too large.']]) {
        const sent = [], names = {}, good = tv(names);
        const {globals: browser, log, $} = fakePage({fetch: (path, options) => (sent.push(path), good(path, options))});
        await settled();
        choose($(id), {name: 'x', size: 499500, ...file});
        await $(button).onclick();
        assert.equal($(msg).textContent, says);
        assert.equal($(id).files.length, 0);
        assert.ok(!sent.some(path => /restore|channels.add/.test(path)), 'nothing is sent');
        names.lang = 'de';
        await browser.poll();
        assert.equal(log.reloaded, 1);
    }
    // One the TV had no room for just then can be sent again.
    const good = tv(), {$} = fakePage({fetch: (path, options) => path === '/worldtv/restore' ? Promise.resolve({ok: false, status: 500}) : good(path, options)});
    await settled();
    choose($('file'), {name: 'backup.json', size: 2, text: async () => '{}'});
    await $('restore').onclick();
    assert.equal($('file').files.length, 1);
});

test('the page is not loaded again before an answer has been read whole', async () => {
    const names = {}, good = tv(names);
    let read;
    const {globals: browser, log, $} = fakePage({fetch: (path, options) => path === '/worldtv/sync/find'
        ? Promise.resolve({ok: true, status: 200, json: () => new Promise(done => read = () => done({name: 'Den', peers: []}))}) : good(path, options)});
    await settled();
    names.lang = 'de';
    const finding = $('findTvs').onclick();
    await settled();
    await browser.poll();
    assert.equal(log.reloaded, 0, 'the TVs found are still on their way');
    read();
    await finding;
    assert.match($('syncMsg').textContent, /No other TVs found/);
    await browser.poll();
    assert.equal(log.reloaded, 1);
});

// The owner's words (2026-12-29).
test('a VPN on the TV that stops a sync is named', async () => {
    const good = tv(), VPN = 'VPN detected. Turn off your VPN before attempting to sync.';
    let peers = [], vpn = true;
    const {$} = fakePage({fetch: (path, options) => path === '/worldtv/sync/find'
        ? Promise.resolve({ok: true, status: 200, json: async () => ({name: 'Den', peers, vpn})})
        : path === '/worldtv/sync/copy' ? Promise.resolve({ok: true, status: 200, json: async () => ({result: 'vpn'})}) : good(path, options)});
    await settled();
    await $('findTvs').onclick();
    assert.equal($('syncMsg').textContent, VPN);
    vpn = false;
    await $('findTvs').onclick();
    assert.match($('syncMsg').textContent, /^No other TVs found/);
    // Switched on after the TV was found.
    peers = [{id: 'other', name: 'Attic'}];
    await $('findTvs').onclick();
    await $('peers').all().find(e => e.onclick).onclick();
    await settled();
    assert.equal($('syncMsg').textContent, VPN);
});

// Owner (2026-12-30): "add settings to change what appears in the guide rows too": many switches in one setting, folded until asked for.
test('a setting of many switches has a box for each and sends only the one that was ticked', async () => {
    const sent = [];
    const {globals: browser} = fakePage({fetch: (path, options = {}) => {
        if (path === '/worldtv/settings/set') sent.push(JSON.parse(options.body));
        return new Promise(() => {});
    }});
    const row = {type: 'switches', id: 'guideDetails', title: 'Guide details', desc: 'Which details',
        options: [['guideDetails.flag', 'Flag', false], ['guideDetails.quality', 'Quality', true]]};
    const {node, sync, at} = browser.rowNode(row, 0);
    assert.equal(node.tagName, 'DETAILS');
    assert.match(node.children[0].textContent, /Guide details.*Which details.*1 \/ 2$/, 'says how many are shown, as the TV does');
    const boxes = node.querySelectorAll('[data-id]').filter(b => b.tagName === 'INPUT');
    assert.deepEqual(boxes.map(b => [b.dataset.id, b.checked]), [['guideDetails.flag', false], ['guideDetails.quality', true]]);
    assert.equal(at('guideDetails.quality'), boxes[1], 'the box that had the focus');
    boxes[0].checked = true;
    boxes[0].onchange();
    await settled();
    assert.deepEqual(sent, [{id: 'guideDetails.flag', value: 'on'}]);
    sync();
    assert.equal(boxes[0].checked, false, 'as the TV has it, when it never took the change');
});

// Owner (2026-12-30): "allow you to change their order": a button up and one down beside each, and the pressed one keeps the focus.
test('switches with an order can be moved up and down', async () => {
    const sent = [];
    const {globals: browser} = fakePage({fetch: (path, options = {}) => {
        if (path === '/worldtv/settings/set') sent.push(JSON.parse(options.body));
        return new Promise(() => {});
    }});
    const {node, at} = browser.rowNode({type: 'switches', ordered: true, id: 'rowBadge', title: 'Channel badge', desc: 'Which details',
        options: [['rowBadge.category', 'Category', true], ['rowBadge.quality', 'Quality', false], ['rowBadge.lock', 'Region lock', true]]}, 4);
    assert.match(node.children[0].textContent, /Channel badge.*Which details.*2 \/ 3$/);
    const all = node.querySelectorAll('[data-id]'), buttons = all.filter(b => b.tagName === 'BUTTON');
    assert.deepEqual(all.filter(b => b.tagName === 'INPUT').map(b => b.checked), [true, false, true]);
    assert.deepEqual(buttons.map(b => [b.attributes['aria-label'], !!b.disabled]), [['Move up: Category', true], ['Move down: Category', false],
        ['Move up: Quality', false], ['Move down: Quality', false], ['Move up: Region lock', false], ['Move down: Region lock', true]]);
    buttons[2].onclick();
    await settled();
    assert.deepEqual(sent, [{id: 'rowBadge.quality', value: 'up'}]);
    assert.equal(at('rowBadge.quality.up'), buttons[2]);
    assert.equal(at('rowBadge.category.up'), buttons[1], 'it is the first now: the button beside it');
    assert.equal(at('rowBadge.lock.down'), buttons[4], 'it is the last now');
    assert.equal(at('rowBadge.lock').tagName, 'INPUT');
});

// Review of 2026-12-30: the page is drawn again after each change and for each one made on the TV, and the folded setting's own line lost the focus.
test('the line that folds a setting of many switches keeps the focus when the page is drawn again', async () => {
    const has = {}, answer = tv(has);
    let shown = false;
    const {globals: browser, document, $} = fakePage({fetch: async (path, options) => {
        const response = await answer(path, options);
        if (!String(path).startsWith('/worldtv/settings.json')) return response;
        const model = await response.json();
        model.sections[0].rows.push({type: 'switches', id: 'guideDetails', title: 'Guide details', desc: 'Which details',
            options: [['guideDetails.flag', 'Flag', shown], ['guideDetails.quality', 'Quality', true]]});
        return {...response, json: async () => model, text: async () => JSON.stringify(model)};
    }, hash: '#settings-0'});
    await settled();
    const line = () => $('setRows').querySelectorAll('[data-id]').find(c => c.dataset.id === 'guideDetails');
    const before = line();
    before.focus();
    shown = true; // on the TV
    has.name = 'Bedroom'; // which tells the page that something is new
    await browser.poll();
    await settled();
    assert.match(line().textContent, /2 \/ 2$/, 'the page was never drawn again');
    assert.ok(document.activeElement === line(), 'the line lost the focus');
});

// Found in the translation review of 2026-12-31: an English "?" was put after the translated name of what is about to be done.
test('a setting\'s button asks first, with the question mark of the page\'s language', async () => {
    assert.doesNotMatch(script, /\+\s*'\?'/);
    const source = readFileSync(new URL('../../main/java/app/worldtv/CompanionPage.java', import.meta.url), 'utf8');
    assert.match(source, /confirm\(f\('\{\{%s\?\}\}',r\.title\)\)/);
    const good = tv(), sent = [], asked = [];
    const {globals: browser, $} = fakePage({hash: '#settings-0', fetch: async (path, options) => {
        if (path === '/worldtv/settings/run') sent.push(JSON.parse(options.body).id);
        if (path !== '/worldtv/settings.json') return good(path, options);
        return {ok: true, status: 200, json: async () => ({rev: 1, lang: 'en', tv: {name: 'Living room', model: 'TV', ip: '192.0.2.7'}, sections: [{icon: '',
            title: 'History', rows: [{type: 'action', id: 'clearStats', title: 'Clear stats', desc: '', available: true, confirm: true}]}]})};
    }});
    await settled();
    const clear = $('setRows').querySelectorAll('[data-id]')[0];
    browser.confirm = question => { asked.push(question); return false; };
    clear.onclick();
    await settled();
    assert.deepEqual([asked, sent], [['Clear stats?'], []]);
    browser.confirm = () => true;
    clear.onclick();
    await settled();
    assert.deepEqual(sent, ['clearStats']);
});

// Owner (2026-12-31): "include "channels" after the number so it's clear what the count is of", as on the TV.
test('the lists of your own channels and stations say what their number is', async () => {
    const good = tv(), own = n => Array.from({length: n}, (_, i) => ({key: 'k' + i, name: 'N' + i, about: ''}));
    const headings = async lists => {
        const {$} = fakePage({fetch: (path, options) => path === '/worldtv/channels.json'
            ? Promise.resolve({ok: true, status: 200, json: async () => ({rev: 1, ...lists})}) : good(path, options)});
        await settled();
        return $('mine').children.filter(c => c.className === 'grp').map(c => c.textContent);
    };
    assert.deepEqual(await headings({tv: own(5), radio: own(1)}), ['My channels · 5 channels', 'My stations · 1 station']);
    assert.deepEqual(await headings({tv: own(1), radio: own(12)}), ['My channels · 1 channel', 'My stations · 12 stations']);
});
