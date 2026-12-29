import {test} from 'node:test';
import assert from 'node:assert/strict';
import {fakePage, settled} from './fake-page.mjs';

test('retry failed settings and channels once, then leave unchanged revisions alone', async () => {
    const calls = {};
    async function fetch(path) {
        calls[path] = (calls[path] || 0) + 1;
        if (path === '/worldtv/status') return {ok: true, text: async () => '7 8'};
        if (calls[path] === 1) return {ok: false, status: 503};
        return {ok: true, json: async () => path.endsWith('settings.json')
            ? {lang: 'en', rev: 7, sections: []} : {rev: 8, tv: [], radio: []}};
    }
    const {globals: browser, $} = fakePage({fetch}); // includes the initial poll
    await settled();
    await browser.poll();
    await settled();
    await browser.poll();
    await settled();
    assert.deepEqual(calls, {'/worldtv/status': 3, '/worldtv/settings.json': 2, '/worldtv/channels.json': 2});
    assert.equal($('addMsg').textContent, "");
    assert.equal($('setMsg').textContent, "");
});
