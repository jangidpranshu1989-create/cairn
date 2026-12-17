// @ts-check
// budget.js (steps/time/tokens, user waits excluded) and redact.js (no secrets in logs/traces).
const test = require('node:test');
const assert = require('node:assert/strict');
const { Budget, estimateTokens } = require('../src/main/agent/budget');
const { Redactor, sensitiveField } = require('../src/main/agent/redact');

test('Budget reports the first exhausted limit', () => {
  let now = 0; const b = new Budget({ maxSteps: 3, maxMs: 1000, maxTokens: 100, now: () => now });
  assert.equal(b.exceeded(), '');
  b.step(); b.step(); b.step(); assert.equal(b.exceeded(), 'steps');
  const t = new Budget({ maxSteps: 99, maxMs: 1000, maxTokens: 100, now: () => now }); now = 1000; assert.equal(t.exceeded(), 'time');
  now = 0; const k = new Budget({ maxSteps: 99, maxMs: 1e9, maxTokens: 100, now: () => now }); k.addUsage({ total_tokens: 150 }); assert.equal(k.exceeded(), 'tokens');
});

test('Budget does not count time spent waiting for the user', () => {
  let now = 0; const b = new Budget({ maxMs: 1000, now: () => now });
  now = 5000; b.addWait(4500);
  assert.equal(b.elapsed(), 500); assert.equal(b.exceeded(), ''); assert.equal(b.remainingMs(), 500);
});

test('Budget estimates tokens when the provider reports no usage', () => {
  const b = new Budget();
  const n = b.addUsage(undefined, [{ content: 'x'.repeat(400) }], { content: 'y'.repeat(40) });
  assert.equal(n, 110); assert.equal(estimateTokens([{ content: 'abcd' }]), 1);
  assert.deepEqual(Object.keys(b.snapshot()).sort(), ['llmCalls', 'ms', 'steps', 'tokens', 'waitedMs']);
});

test('Redactor masks registered secrets, card numbers, tokens and key=value secrets', () => {
  const r = new Redactor(); r.add('wonderland42');
  const t = r.text('typed wonderland42 card 4111 1111 1111 1111 Authorization: Bearer abcdefghijklmnop123 password=hunter2 sk-ABCDEFGHIJKLMNOPQRST');
  assert.ok(!t.includes('wonderland42')); assert.ok(!t.includes('4111')); assert.ok(!t.includes('abcdefghijklmnop123'));
  assert.ok(!t.includes('hunter2')); assert.ok(!t.includes('ABCDEFGHIJKLMNOPQRST'));
});

test('Redactor.value deep-redacts sensitive keys and leaves ordinary data alone', () => {
  const r = new Redactor();
  const v = r.value({ url: 'https://x.test/login', args: { password: 'p@ss', text: 'hello' }, list: [{ otp: '123456' }] });
  assert.equal(v.url, 'https://x.test/login'); assert.equal(v.args.password, '[redacted]'); assert.equal(v.args.text, 'hello'); assert.equal(v.list[0].otp, '[redacted]');
});

test('sensitiveField recognises password, OTP and card fields', () => {
  assert.ok(sensitiveField({ type: 'password' }));
  assert.ok(sensitiveField({ autocomplete: 'one-time-code' }));
  assert.ok(sensitiveField({ name: 'cardNumber' }));
  assert.ok(sensitiveField({ label: 'Verification code' }));
  assert.ok(!sensitiveField({ type: 'text', name: 'email', label: 'Email' }));
});
