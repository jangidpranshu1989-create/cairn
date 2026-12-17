// @ts-check
// Safety rules: which labels/URLs count as irreversible (payments, deletes, sends) and need the user's OK.
require('./helpers/electron-stub');
const test = require('node:test');
const assert = require('node:assert/strict');
const { _test: { FINAL_ACTION, PAY_URL, DESTRUCTIVE }, DEFS } = require('../src/main/agent/tools');
const { friendlyNetError } = require('../src/main/agent/actions');

test('payment / order buttons are final actions', () => {
  for (const l of ['Place order', 'Place your order', 'Pay now', 'Pay ₹1,299', 'Confirm and pay', 'Complete purchase', 'Proceed to pay', 'Submit order', 'भुगतान करें'])
    assert.ok(FINAL_ACTION.test(l), l);
  for (const l of ['Add to cart', 'Search', 'Payment methods help', 'Continue shopping']) assert.ok(!FINAL_ACTION.test(l), l);
});

test('checkout and payment URLs are recognised', () => {
  for (const u of ['https://s.test/checkout', 'https://s.test/store/checkout?x=1', 'https://s.test/cart?step=payment', 'https://api.razorpay.com/x']) assert.ok(PAY_URL.test(u), u);
  for (const u of ['https://s.test/shop', 'https://s.test/blog/how-to-pay-less']) assert.ok(!PAY_URL.test(u), u);
});

test('destructive labels need confirmation, ordinary ones do not', () => {
  for (const l of ['Delete', 'Delete account', 'Remove my account', 'Send', 'Send message', 'Transfer funds', 'Unsubscribe', 'Cancel my subscription', 'Empty trash', 'Permanently delete', 'Deactivate', 'हटाएं'])
    assert.ok(DESTRUCTIVE.test(l), l);
  for (const l of ['Search', 'Sign in', 'Next page', 'Save', 'Sender settings', 'Read more', 'Cancel'])
    assert.ok(!DESTRUCTIVE.test(l), l);
});

test('network errors become actionable messages', () => {
  assert.match(friendlyNetError('ERR_NAME_NOT_RESOLVED'), /address could not be found/);
  assert.match(friendlyNetError('ERR_CONNECTION_REFUSED'), /refused/);
  assert.match(friendlyNetError('ERR_TIMED_OUT'), /did not answer in time/);
  assert.match(friendlyNetError('ERR_CERT_DATE_INVALID'), /certificate/);
  assert.equal(friendlyNetError('weird'), 'weird');
});

test('every tool definition is a strict, well-formed schema', () => {
  const names = new Set();
  for (const d of DEFS) {
    assert.equal(d.type, 'function'); const f = d.function;
    assert.match(f.name, /^[a-z_]+$/); assert.ok(!names.has(f.name), 'duplicate ' + f.name); names.add(f.name);
    assert.ok(f.description && f.description.length > 10, f.name);
    const p = /** @type {any} */ (f.parameters || { properties: {} });
    for (const r of p.required || []) assert.ok(p.properties[r], `${f.name}.${r} required but not defined`);
  }
  for (const n of ['open_url', 'read_page', 'click', 'click_text', 'type', 'scroll', 'press_key', 'go_back', 'wait', 'list_tabs', 'switch_tab', 'ask_user', 'request_approval']) assert.ok(names.has(n), n);
});
