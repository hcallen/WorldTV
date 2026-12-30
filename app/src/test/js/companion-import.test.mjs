import {test} from 'node:test';
import assert from 'node:assert/strict';
import {fakePage, settled} from './fake-page.mjs';

// Found in the release review of 2026-12-29: adding a playlist again that changed nothing said "Added 2000 channels"
// and fetched the whole list once more.
test('adding what the TV has already says so, and does not fetch the list again', async () => {
    let answer, lists = 0;
    const ok = body => ({ok: true, status: 200, json: async () => body, text: async () => '1 1'});
    const {$} = fakePage({fetch: async path => {
        if (path === '/worldtv/channels/add') return ok(answer);
        if (path === '/worldtv/channels.json') return lists++, ok({rev: 1, tv: [], radio: []});
        return ok({rev: 1, lang: 'en', tv: {name: 'Living room', model: 'TV', ip: '192.0.2.7'}, sections: []});
    }});
    await settled();
    async function add(reply) {
        answer = reply;
        lists = 0;
        $('link').value = 'https://tv.example/list.m3u';
        await $('add').onclick();
        await settled();
        return [$('addMsg').textContent, lists];
    }
    assert.deepEqual(await add({ok: true, added: 0, name: 'One'}), ['Nothing new', 0]);
    assert.equal($('link').value, '', 'the link is done with');
    assert.deepEqual(await add({ok: true, added: 1, name: 'Two'}), ['Added Two', 1]);
});
