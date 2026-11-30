// Chat stays in the user's language, photos take the fast path, and invented widget JSON still renders.
import test from 'node:test';
import assert from 'node:assert/strict';
import { detectScript, turnScript, photoNeedsTools, uiHint, wantsBuild } from '../src/chatbot/engine.js';
import { normalizeUi, normalizeSpec } from '../src/chatbot/uifix.js';

test('Hinglish without the usual words is not mistaken for English', () => {
  assert.equal(detectScript('tic tac toe khelte h'), 'hinglish');
  assert.equal(detectScript('chal game khelte'), 'hinglish');
  assert.equal(detectScript('Tic tac toe'), '');
  assert.equal(detectScript('Build me a todo app with dark mode'), 'english');
});

test('short or unclear turns follow the conversation language', () => {
  const earlier = ['yrr mujhe ek app bana do', 'kya haal h'];
  assert.equal(turnScript('ok', earlier), 'hinglish');
  assert.equal(turnScript('Tic tac toe', earlier), 'hinglish');
  assert.equal(turnScript('nice one bro', earlier), 'hinglish');
  assert.equal(turnScript('Please explain how photosynthesis works in plants', earlier), 'english');
});

test('photo questions only use tools when they need them', () => {
  assert.equal(photoNeedsTools('ye kya hai'), false);
  assert.equal(photoNeedsTools('ye kaunsa phone hai'), false);
  assert.equal(photoNeedsTools('is phone ka price kya hai'), true);
  assert.equal(photoNeedsTools('ye math solve karo'), true);
});

test('tic-tac-toe asks for the game widget, not a build', () => {
  assert.match(uiHint('tic tac toe khelte h'), /"game"/);
  assert.equal(wantsBuild('tic tac toe khelte h'), false);
});

test('invented widget JSON becomes a real ui block', () => {
  const raw = 'Sure.\n\n```json\n{ "type":"tic-tac-toe", "title":"Tic-Tac-Toe", "player":"X", "board":[["",""],["",""],["",""]] }\n```\nGo';
  const out = normalizeUi(raw);
  assert.match(out, /```ui\n\{"type":"game","game":"tictactoe"/);
  assert.doesNotMatch(out, /board/);
  assert.equal(normalizeUi('```json\n{"a":1}\n```'), '```json\n{"a":1}\n```');
  assert.equal(normalizeSpec({ type: 'Chart', labels: [] }).type, 'chart');
  assert.equal(normalizeSpec({ type: 'game', game: 'chess' }), null);
});

test('Cairn remembers other recent chats and talks warmer in casual chat', async () => {
  const store = await import('../src/chatbot/store.js');
  const { systemPrompt, chatTemperature } = await import('../src/chatbot/engine.js');
  const a = store.createThread('u_recent', 'Home loan EMI');
  store.addMessage(a.id, 'u_recent', 'user', '20 lakh ka EMI kitna banega?');
  const b = store.createThread('u_recent', 'New chat');
  const recent = store.recentChats('u_recent', b.id);
  assert.equal(recent.length, 1);
  assert.match(recent[0].last, /EMI/);
  const sys = systemPrompt({ name: 'Pranshu', prefs: {}, mem: [], recent });
  assert.match(sys, /RECENT CHATS[\s\S]*Home loan EMI/);
  assert.doesNotMatch(systemPrompt({ prefs: {}, mem: [] }), /RECENT CHATS/);
  assert.equal(chatTemperature({ text: 'kya haal h bhai' }), 0.85);
  assert.equal(chatTemperature({ text: 'fix this bug' }), 0.7);
  assert.equal(chatTemperature({ build: true, text: 'bana do' }), 0.4);
});
