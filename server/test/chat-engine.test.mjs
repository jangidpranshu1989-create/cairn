// Language detection, build intent, auto-artifacts and memory filters in the chat engine (no network).
import test from 'node:test';
import assert from 'node:assert/strict';
import { detectScript, wantsBuild, liftArtifact, worthRemembering } from '../src/chatbot/engine.js';
import { speakable } from '../src/chatbot/eleven.js';

test('English stays English; Hinglish and Devanagari are detected', () => {
  assert.equal(detectScript('Build me a todo app with dark mode'), 'english');
  assert.equal(detectScript('par what is the plan for today'), 'english');
  assert.equal(detectScript('ek calculator bana do yaar'), 'hinglish');
  assert.equal(detectScript('mujhe batao ye kya hai'), 'hinglish');
  assert.equal(detectScript('मुझे बताओ'), 'devanagari');
});

test('build requests are recognised in English and Hinglish', () => {
  for (const t of ['make a landing page for my gym', 'create a snake game', 'ek calculator bana do', 'mere liye portfolio website bana de']) assert.ok(wantsBuild(t), t);
  for (const t of ['what is react', 'how does a calculator work', 'write a python script']) assert.ok(!wantsBuild(t), t);
});

test('a pasted HTML page becomes a live-preview artifact', () => {
  const F = '```';
  const html = '<!doctype html><html><head><title>Todo</title></head><body>\n' + '<div></div>\n'.repeat(16) + '</body></html>';
  const ctx = { artifacts: [] };
  const r = liftArtifact(`Here you go:\n${F}html\n${html}\n${F}\nEnjoy`, ctx, 'todo app');
  assert.ok(r);
  assert.equal(r.art.type, 'html');
  assert.equal(r.art.title, 'Todo');
  assert.equal(r.art.version, 1);
  assert.ok(!r.text.includes('<!doctype'));
  // Same title again revises the same artifact.
  const r2 = liftArtifact(`${F}html\n${html}\n${F}`, ctx, '');
  assert.equal(r2.art.id, r.art.id);
  assert.equal(r2.art.version, 2);
  // Short snippets stay in the chat.
  assert.equal(liftArtifact(`${F}html\n<b>hi</b>\n${F}`, { artifacts: [] }, ''), null);
  assert.equal(liftArtifact(`${F}python\nprint(1)\n${F}`, { artifacts: [] }, ''), null);
});

test('only personal messages are checked for memories', () => {
  assert.ok(worthRemembering('mera naam Pranshu hai aur main Kota se hu'));
  assert.ok(worthRemembering("I'm building an Android app in Kotlin"));
  assert.ok(!worthRemembering('thanks'));
  assert.ok(!worthRemembering('what is the capital of France'));
});

test('speech text drops markdown, links and code', () => {
  assert.equal(speakable('**Hi** [there](https://x.com) [1]\n```js\nx()\n```'), 'Hi there');
});
