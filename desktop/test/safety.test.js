// @ts-check
// Safety rules: which labels/URLs count as irreversible (payments, deletes, sends) and need the user's OK.
require('./helpers/electron-stub');
const test = require('node:test');
const assert = require('node:assert/strict');
const { _test: { TRANSIENT_PAGE, FINAL_ACTION, PAY_URL, DESTRUCTIVE, STEP_ACTION, NOT_A_STEP }, DEFS } = require('../src/main/agent/tools');
const { friendlyNetError } = require('../src/main/agent/actions');

test('payment / order buttons are final actions', () => {
  for (const l of ['Place order', 'Place your order', 'Pay now', 'Pay ₹1,299', 'Confirm and pay', 'Complete purchase', 'Proceed to pay', 'Submit order', 'भुगतान करें'])
    assert.ok(FINAL_ACTION.test(l), l);
  for (const l of ['Add to cart', 'Search', 'Payment methods help', 'Continue shopping']) assert.ok(!FINAL_ACTION.test(l), l);
});

test('checkout buttons that name a later non-paying step are not treated as paying', () => {
  const exempt = (/** @type {string} */ l) => STEP_ACTION.test(l) && !NOT_A_STEP.test(l) && !FINAL_ACTION.test(l);
  for (const l of ['Continue to shipping', 'Next: delivery address', 'Proceed to address', 'Continue to review']) assert.ok(exempt(l), l);
  for (const l of ['Continue', 'Continue to payment', 'Proceed to pay', 'Continue to pay $89', 'Next', 'Confirm', 'Continue to place order', 'Review and pay'])
    assert.ok(!exempt(l), l);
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

test('temporary page errors are recognised so the agent retries them', () => {
  for (const t of ['Could not load status (error 503). Try again.', '502 Bad Gateway', 'Service temporarily unavailable', 'Something went wrong, please try again', 'Error: 429'])
    assert.ok(TRANSIENT_PAGE.test(t), t);
  for (const t of ['All systems operational', 'Error handling in JavaScript', 'Order #5031 shipped', 'Room 503 is on floor 5']) assert.ok(!TRANSIENT_PAGE.test(t), t);
});
