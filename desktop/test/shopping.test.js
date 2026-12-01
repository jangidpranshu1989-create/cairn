// Price comparison filter: rejects accessories and wrong variants without calling the LLM.
const test = require('node:test');
const assert = require('node:assert/strict');
const Module = require('node:module');

// shopping.js pulls in Electron-backed helpers; stub them so the pure logic can run under plain Node.
const load = Module._load;
Module._load = function (req, parent, ...rest) {
  if (req === './background') return { withPage: async () => { throw new Error('not in tests'); } };
  if (req === '../llm') return {};
  if (req === 'electron') return {};
  return load.call(this, req, parent, ...rest);
};
const { heuristicFilter, STORES } = require('../src/main/agent/shopping');
Module._load = load;

const titles = (q, list) => heuristicFilter(q, list.map(title => ({ title }))).map(i => i.title);

test('keeps the exact model and drops accessories', () => {
  const got = titles('iphone 16 128gb', [
    'Apple iPhone 16 (128 GB) - Black',
    'Apple iPhone 16 Back Cover Case',
    'Apple iPhone 16e (128 GB)',
    'Tempered glass screen protector for iPhone 16',
  ]);
  assert.deepEqual(got, ['Apple iPhone 16 (128 GB) - Black']);
});

test('accessories are kept when the user asks for one', () => {
  const got = titles('iphone 16 case', ['Apple iPhone 16 Silicone Case with MagSafe', 'Apple iPhone 16 (128 GB)']);
  assert.ok(got.includes('Apple iPhone 16 Silicone Case with MagSafe'));
});

test('every store has a search URL and a product-link pattern', () => {
  for (const [region, list] of Object.entries(STORES)) {
    assert.ok(list.length > 0, region);
    for (const s of list) {
      assert.match(s.url('pixel%209'), /^https:\/\//, s.id);
      assert.ok(s.link instanceof RegExp, s.id);
      assert.ok(s.trust > 0 && s.trust <= 1, s.id);
    }
  }
});
