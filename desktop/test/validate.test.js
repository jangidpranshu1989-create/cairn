// @ts-check
// validate.js: model output → validated tool calls with actionable errors (malformed-output handling).
const test = require('node:test');
const assert = require('node:assert/strict');
const { parseArgs, validateArgs, normalizeCalls } = require('../src/main/agent/validate');

const defs = [
  { function: { name: 'click', parameters: { type: 'object', properties: { id: { type: 'number' } }, required: ['id'] } } },
  { function: { name: 'scroll', parameters: { type: 'object', properties: { direction: { type: 'string', enum: ['up', 'down'] } }, required: ['direction'] } } },
  { function: { name: 'open_url', parameters: { type: 'object', properties: { url: { type: 'string' }, new_tab: { type: 'boolean' } }, required: ['url'] } } },
];

test('parseArgs accepts objects, JSON and empty input', () => {
  assert.deepEqual(parseArgs({ a: 1 }), { ok: true, args: { a: 1 } });
  assert.deepEqual(parseArgs('{"a":1}'), { ok: true, args: { a: 1 } });
  assert.deepEqual(parseArgs(''), { ok: true, args: {} });
});

test('parseArgs repairs code fences, trailing commas, single quotes and trailing junk', () => {
  assert.deepEqual(/** @type {any} */ (parseArgs('```json\n{"id": 3,}\n```')).args, { id: 3 });
  assert.deepEqual(/** @type {any} */ (parseArgs("{'url': 'https://x.test'}")).args, { url: 'https://x.test' });
  assert.deepEqual(/** @type {any} */ (parseArgs('{"id": 4} and then I will read')).args, { id: 4 });
});

test('parseArgs rejects garbage and arrays with a readable error', () => {
  const r = parseArgs('click the button');
  assert.equal(r.ok, false); assert.match(/** @type {any} */ (r).error, /not valid JSON/);
  assert.equal(parseArgs([1]).ok, false);
});

test('validateArgs coerces safe types, matches enums case-insensitively, drops unknown keys', () => {
  assert.deepEqual(validateArgs(defs[0], { id: '12', junk: 1 }), { ok: true, args: { id: 12 } });
  assert.deepEqual(validateArgs(defs[0], { id: '[7]' }), { ok: true, args: { id: 7 } });
  assert.deepEqual(validateArgs(defs[1], { direction: 'DOWN' }), { ok: true, args: { direction: 'down' } });
  assert.deepEqual(validateArgs(defs[2], { url: 'a', new_tab: 'true' }), { ok: true, args: { url: 'a', new_tab: true } });
});

test('validateArgs reports missing required fields, bad numbers and bad enums', () => {
  const a = validateArgs(defs[0], {}); assert.equal(a.ok, false); assert.match(/** @type {any} */ (a).error, /"id" is required/);
  const b = validateArgs(defs[0], { id: 'the blue one' }); assert.match(/** @type {any} */ (b).error, /must be a number/);
  const c = validateArgs(defs[1], { direction: 'sideways' }); assert.match(/** @type {any} */ (c).error, /one of up, down/);
});

test('normalizeCalls turns unknown tools and broken JSON into per-call errors, keeps valid ones', () => {
  const { calls } = normalizeCalls({ tool_calls: [
    { id: 'a', function: { name: 'click', arguments: '{"id": 2}' } },
    { id: 'b', function: { name: 'fly', arguments: '{}' } },
    { id: 'c', function: { name: 'click', arguments: 'nope' } },
  ] }, defs);
  assert.deepEqual(calls[0].args, { id: 2 }); assert.equal(calls[0].error, undefined);
  assert.match(calls[1].error, /unknown tool "fly"/);
  assert.match(calls[2].error, /not valid JSON.*Resend click/);
});

test('normalizeCalls recovers tool calls printed as text by weak models', () => {
  const r1 = normalizeCalls({ content: '<tool_call>{"name":"click","arguments":{"id":5}}</tool_call>' }, defs);
  assert.equal(r1.textCalls, true); assert.deepEqual(r1.calls[0].args, { id: 5 });
  const r2 = normalizeCalls({ content: 'Sure:\n```json\n{"name": "scroll", "arguments": {"direction": "down"}}\n```' }, defs);
  assert.deepEqual(r2.calls[0].args, { direction: 'down' });
  const r3 = normalizeCalls({ content: 'The price is $19.99.' }, defs);
  assert.equal(r3.calls.length, 0); assert.equal(r3.textCalls, false);
});

test('normalizeCalls gives every call an id', () => {
  const { calls } = normalizeCalls({ tool_calls: [{ function: { name: 'click', arguments: { id: 1 } } }] }, defs);
  assert.ok(calls[0].id);
});
