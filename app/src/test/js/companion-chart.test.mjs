import {test} from 'node:test';
import assert from 'node:assert/strict';
import {fakePage, find, page, script} from './fake-page.mjs';

const page_ = () => fakePage().globals;

// Owner (2026-12-17): without a scale, a bar's height said nothing. The app sends the step; the bars fit its marks.
test('the charts have a time scale in the step the app sends', () => {
    const min = 60000;
    const box = page_().chart('Last 14 days', {bars: [[30 * min, 10 * min], [0, 0], [5 * min, 0]], step: 15 * min}, false);
    const scale = find(box, 'scale');
    assert.deepEqual(scale.children.map(s => s.textContent), ['45 min', '30 min', '15 min', '0']);
    const bars = find(box, 'chart').children.map(c => c.children[0].style.height);
    assert.equal(bars[0], 100 * 40 / 45 + '%', 'the tallest bar reaches 40 of the scale\'s 45 minutes');
    assert.equal(bars[1], '0%');

    // Owner (2026-12-17): no box around today's bar; the reading under the chart names today.
    assert.deepEqual(find(box, 'chart').children.map(c => c.className), ['', '', ''], 'a bar in a box of its own');
    assert.ok(!page.includes('.chart>div.now'), 'the page still draws a box around a bar');

    const hours = page_().chart('Month by month', {bars: [[150 * min, 0]], step: 60 * min}, true);
    assert.deepEqual(find(hours, 'scale').children.map(s => s.textContent), ['3 h', '2 h', '1 h', '0']);
});

// Owner (2026-12-31): "it is missing all labels on the x axis for the bar charts". Dates for the days, counted back from
// the one the TV sends, whatever day it is here; the months' names for the year.
test('every bar has its date or month under it', () => {
    const labels = box => find(box, 'axis').children.map(s => s.textContent), bars = n => Array.from({length: n}, () => [60000, 0]);
    const days = page_().chart('Last 14 days', {bars: bars(14), step: 60000, last: '2027-01-03'}, false);
    assert.deepEqual(labels(days), ['Dec 21', 'Dec 22', 'Dec 23', 'Dec 24', 'Dec 25', 'Dec 26', 'Dec 27', 'Dec 28', 'Dec 29', 'Dec 30', 'Dec 31', 'Jan 1', 'Jan 2', 'Jan 3']);
    assert.deepEqual(find(days, 'axis').children.map(s => s.className === 'now'), [...Array(13).fill(false), true], 'today\'s is lit');
    assert.equal(find(days, 'chart').children[0].attributes['aria-label'], 'Dec 21 · TV 1 min · Radio 0 min');
    const months = page_().chart('Month by month', {bars: bars(12), step: 60000}, true);
    assert.deepEqual(labels(months), ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']);
});

// Found while testing (2026-12-17): Habits said "1 days". One day is "1 day", as in the app.
test('streaks of one day say "1 day"', () => {
    const browser = page_();
    assert.equal(browser.days(1), '1 day');
    assert.equal(browser.days(0), '0 days');
    assert.equal(browser.days(12), '12 days');
    assert.ok(!/\+' days'/.test(script), 'a count of days written without days()');
});

// Owner (2026-12-26): "replace 'Countries explored' with the top countries and include the country's flag before
// their name". The TV sends each as it shows it; the page lists them under the app's heading, with their times.
test('Stats lists the top countries, each with its flag before its name', () => {
    const browser = page_(), box = browser.document.createElement('div'), min = 60000;
    const mode = {total: 0, week: 0, count: 0, year: 0, top: [], yearTop: []}, none = {bars: [[0, 0]], step: 15 * min};
    browser.renderStats(box, {tv: mode, radio: mode, days: none, months: none, streak: 0, best: 0, average: 0,
        data: {today: '0 B', week: '0 B', month: '0 B', total: '0 B', year: '0 B', split: ''},
        countries: [['NZ', 125 * min, '🇳🇿  New Zealand'], ['CA', 40 * min, '🇨🇦  Canada']],
        year: 2026, active: 0, yearBest: 0, busiest: '', peak: 0});
    const titles = [], rows = [];
    (function walk(node) {
        for (const child of node.children || []) {
            if (child.tagName === 'H2') titles.push(child.textContent);
            if (child.className === 'hrow') rows.push(child.children.map(c => c.textContent));
            walk(child);
        }
    })(box);
    assert.ok(!titles.some(t => /failed/.test(t)), 'streams that failed are listed: ' + titles.join(', ')); // owner, 2026-12-29: "not very useful"
    assert.ok(titles.includes('Top countries'), 'no Top countries among ' + titles.join(', '));
    assert.ok(!titles.some(t => t.startsWith('Countries explored')), 'Countries explored is still there');
    assert.ok(rows.some(r => r[0] === '🇳🇿  New Zealand' && r[1] === '2 h 5 min'), 'New Zealand\'s row: ' + JSON.stringify(rows));
    assert.ok(rows.some(r => r[0] === '🇨🇦  Canada' && r[1] === '40 min'), 'Canada\'s row: ' + JSON.stringify(rows));
});
