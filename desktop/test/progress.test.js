// @ts-check
// Agent loop guard: the journal, repeat detection and escalation that make every task end with an answer.
const test = require('node:test');
const assert = require('node:assert/strict');
const { Progress, normUrl } = require('../src/main/agent/progress');

test('normUrl drops scheme, www, tracking params and trailing slashes', () => {
  assert.equal(normUrl('https://www.amazon.in/dp/B0ABC/?tag=x&utm_source=y&color=red#top'), 'amazon.in/dp/b0abc?color=red');
  assert.equal(normUrl('http://m.flipkart.com/p/itm123/'), 'flipkart.com/p/itm123');
  assert.equal(normUrl(''), '');
});

test('repeated navigation is skipped after two tries', () => {
  const p = new Progress();
  const args = { url: 'https://shop.example/p/1?utm_source=a' };
  assert.equal(p.shouldSkip('open_url', args, ''), false);
  p.record('open_url', args, 'https://shop.example/p/1', 'Phone', 'ok');
  p.record('open_url', { url: 'https://shop.example/p/1' }, 'https://shop.example/p/1', 'Phone', 'ok');
  assert.equal(p.shouldSkip('open_url', args, ''), true);
  assert.match(p.skipMessage('open_url', args, ''), /SKIPPED/);
});

test('out-of-stock pages are never reopened', () => {
  const p = new Progress();
  p.record('open_url', { url: 'https://s.example/p/9' }, 'https://s.example/p/9', 'Item', 'Price ₹999\nOUT OF STOCK');
  assert.equal(p.shouldSkip('open_url', { url: 'https://s.example/p/9' }, ''), true);
  assert.match(p.text(), /OUT OF STOCK \(never reopen\)/);
});

test('escalates nudge → firm → wrap when nothing new happens', () => {
  const p = new Progress();
  p.record('open_url', { url: 'https://a.example' }, 'https://a.example', 'A', 'ok');
  const seen = [];
  for (let i = 0; i < 10; i++) { p.record('scroll', {}, 'https://a.example', 'A', 'ok'); seen.push(p.verdict(0, 100, 50)); }
  assert.ok(seen.includes('nudge') && seen.includes('firm') && seen.includes('wrap'));
  assert.ok(seen.indexOf('nudge') < seen.indexOf('firm') && seen.indexOf('firm') < seen.indexOf('wrap'));
});

test('time budget forces a wrap-up', () => {
  const p = new Progress();
  assert.equal(p.verdict(120, 100, 50), 'wrap');
});
