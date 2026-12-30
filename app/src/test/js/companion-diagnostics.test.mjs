import {test} from 'node:test';
import assert from 'node:assert/strict';
import {fakePage, settled} from './fake-page.mjs';

/** What the TV answers for its diagnostics: the newest session first, as it sends them. */
const answer = {system: 'WorldTV on a TV', sessions: [
    {start: 1798286400000, end: 1798290000000, events: 'one\ntwo\nthree', crashes: 0, exits: [], version: '2026.12.8'},
    {start: 1798200000000, end: 1798203600000, events: 'one', crashes: 1, exits: ['closed'], version: '2026.12.7'}],
    crashes: [{time: 1798203000000, headline: 'It stopped', text: 'why'}]};

test('every diagnostics entry starts closed, the newest too (owner, 2026-12-26)', async () => {
    async function fetch(path) {
        if (path === '/worldtv/diagnostics.json') return {ok: true, json: async () => answer};
        return new Promise(() => {});
    }
    const {globals: browser, $} = fakePage({fetch});
    await browser.load();
    await settled();
    const entries = $('sessions').children.filter(e => e.tag === 'details');
    assert.equal(entries.length, 2, 'an entry for each session');
    assert.match(entries[0].children[0].textContent, / Events: 3$/, 'the newest one first');
    for (const e of entries) assert.ok(!e.open, 'open: ' + e.children[0].textContent);
    for (const e of $('crashes').all().filter(e => e.tag === 'details')) assert.ok(!e.open);
});

test('crash reports are apart from the session logs (owner, 2026-12-29)', async () => {
    let now = answer;
    async function fetch(path) {
        if (path === '/worldtv/diagnostics.json') return {ok: true, json: async () => now};
        return new Promise(() => {});
    }
    const {globals: browser, $} = fakePage({fetch});
    await browser.load();
    await settled();
    const text = id => $(id).all().map(e => e.textContent).join('\n');
    assert.equal($('crashes').children.filter(e => e.tag === 'details').length, 1);
    assert.match(text('crashes'), /It stopped/);
    assert.match(text('crashes'), /why/);
    assert.doesNotMatch(text('sessions'), /It stopped|why/);
    assert.match(text('sessions'), /Crashes: 1/, 'the session it was in says so');
    now = {system: 'WorldTV on a TV', sessions: [], crashes: [], sessionsOff: false, crashesOff: false};
    await browser.load();
    await settled();
    assert.match(text('sessions'), /No session logs saved/);
    assert.match(text('crashes'), /No crash reports saved/);
    for (const id of ['clearSessions', 'clearCrashes']) assert.ok($(id).hidden, 'nothing to delete: ' + id);
    now = {...now, sessionsOff: true};
    await browser.load();
    await settled();
    assert.match(text('sessions'), /Session logs are off/);
    assert.match(text('crashes'), /No crash reports saved/);
    now = {...now, crashesOff: true};
    await browser.load();
    await settled();
    assert.match(text('crashes'), /Crash reports are off/);
});

test('each list has a Refresh button that shows what is new and leaves open what is being read (owner, 2026-12-29)', async () => {
    let now = answer;
    const {globals: browser, $} = fakePage({fetch: async path => path === '/worldtv/diagnostics.json' ? {ok: true, json: async () => now} : new Promise(() => {})});
    const entries = id => $(id).children.filter(e => e.tag === 'details');
    await browser.load();
    entries('sessions')[1].open = true;
    entries('crashes')[0].open = true;
    now = {...answer, sessions: [{...answer.sessions[0], start: 1798300000000, end: 1798300060000}, ...answer.sessions]};
    await $('refreshSessions').onclick();
    assert.deepEqual(entries('sessions').map(e => !!e.open), [false, false, true]);
    assert.deepEqual(entries('crashes').map(e => !!e.open), [true]);
    now = {...now, crashes: [{time: 1798300050000, headline: 'Again', text: 'why'}, ...answer.crashes]};
    await $('refreshCrashes').onclick();
    assert.deepEqual(entries('crashes').map(e => !!e.open), [false, true]);
});

test('session logs and crash reports are deleted apart, each after asking', async () => {
    const sent = [];
    let has = {...answer};
    async function fetch(path) {
        if (path === '/worldtv/diagnostics.json') return {ok: true, json: async () => has};
        if (path.startsWith('/worldtv/diagnostics/clear/')) {
            sent.push(path);
            has = {...has, [path.split('/').pop()]: []};
            return {ok: true, status: 200, json: async () => ({ok: true})};
        }
        return new Promise(() => {});
    }
    const {globals: browser, $} = fakePage({fetch});
    await browser.load();
    let asked = '';
    browser.confirm = question => { asked = question; return false; };
    await $('clearCrashes').onclick();
    assert.match(asked, /crash reports/);
    assert.deepEqual(sent, [], 'answered no');
    browser.confirm = question => { asked = question; return true; };
    await $('clearCrashes').onclick();
    assert.deepEqual(sent, ['/worldtv/diagnostics/clear/crashes']);
    assert.ok($('clearCrashes').hidden);
    assert.equal($('crashesMsg').textContent, 'Crash reports deleted');
    assert.ok(!$('clearSessions').hidden, 'the session logs are still there');
    await $('clearSessions').onclick();
    assert.match(asked, /session logs/);
    assert.equal(sent[1], '/worldtv/diagnostics/clear/sessions');
    assert.ok($('clearSessions').hidden);
    assert.equal($('sessionsMsg').textContent, 'Session logs deleted');
});

/** A TV that answers each request for the diagnostics when the test says so. */
function slowTv({clear = {ok: true, status: 200, json: async () => ({ok: true})}} = {}) {
    const asked = [];
    const {globals: browser, $} = fakePage({fetch: path => path === '/worldtv/diagnostics.json' ? new Promise((done, lost) => asked.push({
        give: d => done({ok: true, status: 200, json: async () => d}), refuse: () => done({ok: false, status: 500}), lose: () => lost(new Error('no network'))}))
        : path.startsWith('/worldtv/diagnostics/clear/') ? Promise.resolve(clear) : new Promise(() => {})});
    return {browser, $, asked, entries: id => $(id).children.filter(e => e.tag === 'details').length};
}

test('a deletion the TV could not do says so in its card and leaves the list', async () => {
    const {browser, $, asked, entries} = slowTv({clear: {ok: false, status: 500}});
    browser.load();
    asked[0].give(answer);
    await settled();
    await $('clearSessions').onclick();
    assert.equal($('sessionsMsg').textContent, 'That did not work.');
    assert.equal($('crashesMsg').textContent, '');
    assert.equal(entries('sessions'), 2);
});

test('what was deleted stays gone when the list cannot be loaded again, and the error is told', async () => {
    const {browser, $, asked, entries} = slowTv();
    browser.load();
    asked[0].give(answer);
    await settled();
    $('clearSessions').onclick();
    await settled();
    assert.equal(entries('sessions'), 0, 'before the TV answers');
    assert.equal(entries('crashes'), 1);
    asked[1].refuse();
    await settled();
    assert.equal(entries('sessions'), 0);
    assert.equal($('sessionsMsg').textContent, 'That did not work.');
});

test('an answer from before a deletion does not bring back what was deleted, whichever comes first', async () => {
    const without = {...answer, sessions: []};
    for (const order of [['old', 'new'], ['new', 'old'], ['new', 'oldFails']]) {
        const {browser, $, asked, entries} = slowTv();
        browser.load();
        asked[0].give(answer);
        await settled();
        $('refreshSessions').onclick();
        $('clearSessions').onclick();
        await settled();
        assert.equal(asked.length, 3);
        for (const which of order) {
            if (which === 'old') asked[1].give(answer);
            else if (which === 'oldFails') asked[1].refuse();
            else asked[2].give(without);
            await settled();
            assert.equal(entries('sessions'), 0, order + ': after ' + which);
        }
        assert.notEqual($('sessionsMsg').textContent, 'That did not work.', String(order));
    }
});

test('after a first load that failed, Refresh is there to try again', async () => {
    const {browser, $, asked, entries} = slowTv();
    $('diag').hidden = $('tv').hidden = true; // as the page begins
    browser.load();
    asked[0].lose();
    await settled();
    assert.ok(!$('diag').hidden, 'no Refresh button to be seen');
    assert.ok($('tv').hidden, 'nothing known of the TV yet');
    assert.equal($('sessionsMsg').textContent, 'No answer from the TV.');
    $('refreshCrashes').onclick();
    asked[1].give(answer);
    await settled();
    assert.equal(entries('sessions'), 2);
    assert.ok(!$('tv').hidden);
    assert.equal($('sessionsMsg').textContent, '', 'the error stayed');
});
