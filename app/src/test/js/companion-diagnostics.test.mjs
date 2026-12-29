import {test} from 'node:test';
import assert from 'node:assert/strict';
import {fakePage, settled} from './fake-page.mjs';

/** What the TV answers for its diagnostics: the newest session first, as it sends them. */
const answer = {system: 'WorldTV on a TV', sessions: [
    {start: 1798286400000, end: 1798290000000, events: 'one\ntwo\nthree', crashes: [], exits: [], version: '2026.12.8'},
    {start: 1798200000000, end: 1798203600000, events: 'one', crashes: [{time: 1798203000000, headline: 'It stopped', text: 'why'}], exits: ['closed'], version: '2026.12.7'}]};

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
    assert.match(entries[0].children[0].textContent, / · Events: 3$/, 'the newest one first');
    for (const e of entries) assert.ok(!e.open, 'open: ' + e.children[0].textContent);
    // The crash inside the older one is closed as well, as it always was.
    for (const e of $('sessions').all().filter(e => e.tag === 'details')) assert.ok(!e.open);
});
