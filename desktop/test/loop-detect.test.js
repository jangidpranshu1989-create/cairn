// @ts-check
// progress.js additions: page-state aware repeat keys and loop detection (A→B→A→B, same state over and over).
const test = require('node:test');
const assert = require('node:assert/strict');
const { Progress } = require('../src/main/agent/progress');

test('the same click on a changed page is not a repeat; on an unchanged page it is', () => {
  const p = new Progress();
  for (let i = 0; i < 5; i++) p.record('click', { id: 3 }, 'https://s.test/list', 'L', 'ok', 'state-' + i);
  assert.equal(p.shouldSkip('click', { id: 3 }, 'https://s.test/list', 'state-9'), false);
  const q = new Progress();
  for (let i = 0; i < 3; i++) q.record('click', { id: 3 }, 'https://s.test/list', 'L', 'ok', 'same');
  assert.equal(q.shouldSkip('click', { id: 3 }, 'https://s.test/list', 'same'), true);
});

test('returning to the same page state four times counts as a loop', () => {
  const p = new Progress();
  for (let i = 0; i < 4; i++) p.record('click', { id: i }, 'https://s.test', 'S', 'ok', 'S1');
  assert.equal(p.loops, 1);
});

test('ABAB alternation over six actions counts as a loop and escalates', () => {
  const p = new Progress();
  for (let i = 0; i < 6; i++) p.record(i % 2 ? 'go_back' : 'click', i % 2 ? {} : { id: 1 }, 'https://s.test', 'S', 'ok');
  assert.equal(p.loops, 1);
  assert.notEqual(p.verdict(0, 1e9, 100), 'ok');
});

test('read_page / wait never count as state loops', () => {
  const p = new Progress();
  for (let i = 0; i < 8; i++) p.record('read_page', {}, 'https://s.test', 'S', 'ok', 'S1');
  assert.equal(p.loops, 0);
});

test('a loop keeps the agent from relaxing its escalation', () => {
  const p = new Progress();
  for (let i = 0; i < 6; i++) p.record(i % 2 ? 'go_back' : 'click', i % 2 ? {} : { id: 1 }, 'https://s.test', 'S', 'ok');
  const v = p.verdict(0, 1e9, 100); p.relax();
  assert.ok(['nudge', 'firm'].includes(v)); assert.ok(p.strikes >= 1);
});
