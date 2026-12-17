// @ts-check
// util.js: deadlines, condition polling, retry with backoff, abort.
const test = require('node:test');
const assert = require('node:assert/strict');
const { withTimeout, waitFor, retry, backoff, delay, anySignal, TimeoutError, AbortError, short } = require('../src/main/agent/util');

test('withTimeout rejects with TimeoutError after the deadline and clears its timer', async () => {
  await assert.rejects(withTimeout(new Promise(() => {}), 30, 'thing'), (e) => e instanceof TimeoutError && /thing timed out/.test(e.message));
  assert.equal(await withTimeout(Promise.resolve(7), 1000), 7);
});

test('withTimeout uses the fallback instead of rejecting when given', async () => {
  assert.equal(await withTimeout(new Promise(() => {}), 20, 'x', () => 'fb'), 'fb');
});

test('waitFor resolves as soon as the condition holds, returns null at the deadline', async () => {
  let n = 0;
  const t0 = Date.now();
  assert.equal(await waitFor(() => ++n >= 3 && 'yes', { timeout: 2000, interval: 10 }), 'yes');
  assert.ok(Date.now() - t0 < 1000);
  assert.equal(await waitFor(() => false, { timeout: 40, interval: 10 }), null);
});

test('waitFor treats a throwing condition as not-yet and keeps polling', async () => {
  let n = 0;
  assert.equal(await waitFor(() => { if (++n < 3) throw new Error('not ready'); return 1; }, { timeout: 1000, interval: 5 }), 1);
});

test('waitFor and delay stop on abort', async () => {
  const ac = new AbortController(); setTimeout(() => ac.abort(), 20);
  await assert.rejects(waitFor(() => false, { timeout: 5000, interval: 5, signal: ac.signal }), AbortError);
  const ac2 = new AbortController(); ac2.abort();
  await assert.rejects(delay(1000, ac2.signal), AbortError);
});

test('retry retries retryable errors and returns the eventual value', async () => {
  let calls = 0; const retries = [];
  const v = await retry(async () => { if (++calls < 3) throw new Error('503'); return 'ok'; }, { attempts: 4, base: 1, onRetry: (_e, i) => retries.push(i) });
  assert.equal(v, 'ok'); assert.equal(calls, 3); assert.deepEqual(retries, [0, 1]);
});

test('retry does not retry non-retryable errors', async () => {
  let calls = 0;
  await assert.rejects(retry(async () => { calls++; throw new Error('400 bad'); }, { attempts: 5, base: 1, isRetryable: () => false }), /400/);
  assert.equal(calls, 1);
});

test('retry gives up when the next wait would pass the deadline', async () => {
  let calls = 0;
  await assert.rejects(retry(async () => { calls++; throw new Error('x'); }, { attempts: 10, base: 500, deadline: Date.now() + 100 }));
  assert.equal(calls, 1);
});

test('backoff grows exponentially with jitter and is capped', () => {
  for (let i = 0; i < 20; i++) {
    const b0 = backoff(0, 100), b3 = backoff(3, 100), big = backoff(20, 100, 1000);
    assert.ok(b0 >= 75 && b0 <= 125); assert.ok(b3 >= 600 && b3 <= 1000); assert.ok(big <= 1250);
  }
});

test('anySignal fires on timeout', async () => {
  const s = anySignal([undefined], 20);
  // AbortSignal.timeout timers are unref'd; the guard keeps the event loop alive and fails if abort never fires.
  let guard;
  await Promise.race([new Promise((r) => s.addEventListener('abort', r)), new Promise((_, rej) => { guard = setTimeout(() => rej(new Error('never aborted')), 2000); })]);
  clearTimeout(guard);
  assert.ok(s.aborted);
});

test('short collapses whitespace and truncates', () => {
  assert.equal(short('  a \n  b  ', 10), 'a b');
  assert.equal(short('abcdefghij', 5), 'abcd…');
});

test('retry waits at least as long as the server asked (retryAfter)', async () => {
  let calls = 0; const waits = [];
  await retry(async () => { if (++calls < 2) throw Object.assign(new Error('429'), { retryAfter: 120 }); return 1; }, { attempts: 3, base: 1, onRetry: (_e, _i, w) => waits.push(w) });
  assert.ok(waits[0] >= 120);
});
