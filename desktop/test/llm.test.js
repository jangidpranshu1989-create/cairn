// @ts-check
// llm.js: rate-limit hints from providers are parsed so retries wait the right amount instead of hammering.
require('./helpers/electron-stub');
const test = require('node:test');
const assert = require('node:assert/strict');
const { _test: { retryAfterMs } } = require('../src/main/llm');

const res = (h) => ({ headers: new Headers(h) });
test('Retry-After header wins', () => assert.equal(retryAfterMs(res({ 'retry-after': '7' }), ''), 7000));
test('"retry after Ns" in the message is used when there is no header', () => {
  assert.equal(retryAfterMs(res({}), 'Free limit reached: 1 reply every 45 seconds per network. Retry after 41s, or get…'), 41000);
  assert.equal(retryAfterMs(res({}), 'The Classic API is at its limit right now. Retry after 10s'), 10000);
});
test('unknown wait is 0', () => assert.equal(retryAfterMs(res({}), 'come back later'), 0));
