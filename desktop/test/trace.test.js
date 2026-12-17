// @ts-check
// trace.js: structured log + replayable per-task trace, redacted before it touches disk.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { Logger, Tracer, readTrace } = require('../src/main/agent/trace');
const { Redactor } = require('../src/main/agent/redact');

test('Tracer writes events and a summary that readTrace can load', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'cairn-tr-'));
  const r = new Redactor(); r.add('s3cretpw');
  const tr = new Tracer({ dir, taskId: 't1', redactor: r, screenshots: false });
  tr.event('task', { text: 'log in' });
  tr.event('tool_call', { name: 'type', args: { text: 's3cretpw', password: 'x' } });
  tr.close({ status: 'success', reason: '' });
  const { events, summary } = readTrace(path.join(dir, 'traces', 't1'));
  assert.deepEqual(events.map(e => e.type), ['task', 'tool_call']);
  assert.ok(events.every(e => typeof e.at === 'number'));
  assert.ok(!JSON.stringify(events).includes('s3cretpw'));
  assert.equal(events[1].args.password, '[redacted]');
  assert.equal(summary.status, 'success'); assert.equal(summary.taskId, 't1');
});

test('Tracer keeps only the newest N trace folders', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'cairn-tr-'));
  for (const id of ['a', 'b', 'c', 'd']) new Tracer({ dir, taskId: id, keep: 2, screenshots: false }).event('x');
  assert.deepEqual(fs.readdirSync(path.join(dir, 'traces')).sort(), ['c', 'd']);
});

test('Tracer without a dir is a no-op that never throws', async () => {
  const tr = new Tracer({});
  tr.event('x', { a: 1 }); assert.equal(tr.events.length, 1);
  assert.equal(await tr.screenshot(null, 1), '');
  assert.equal(tr.close({ status: 'ok' }).status, 'ok');
});

test('Logger writes JSON lines with redaction', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'cairn-lg-'));
  const l = new Logger(dir); l.info('hi', { token: 'abc', n: 1 });
  const line = JSON.parse(fs.readFileSync(path.join(dir, 'agent.log'), 'utf8').trim());
  assert.equal(line.msg, 'hi'); assert.equal(line.level, 'info'); assert.equal(line.token, '[redacted]'); assert.equal(line.n, 1);
});

test('secrets learned mid-task are scrubbed from the whole trace when it closes', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'cairn-tr-'));
  const r = new Redactor();
  const tr = new Tracer({ dir, taskId: 't2', redactor: r, screenshots: false });
  tr.event('task', { text: 'log in with password hunter2xyz' });
  tr.event('llm_response', { tool_calls: [{ function: { name: 'type', arguments: '{"id":2,"text":"hunter2xyz"}' } }] });
  r.add('hunter2xyz'); // the type tool found out the field was a password field
  tr.close({ status: 'success' });
  const raw = fs.readFileSync(path.join(dir, 'traces', 't2', 'trace.jsonl'), 'utf8');
  assert.ok(!raw.includes('hunter2xyz'), raw);
  assert.ok(raw.includes('[secret]'));
});

test('event durations never overwrite the event timestamp', () => {
  const tr = new Tracer({});
  const e = tr.event('tool_result', { ms: 99999 });
  assert.equal(e.ms, 99999); assert.ok(e.at < 1000);
});
