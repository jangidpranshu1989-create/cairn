// Chat 2.0: live turns that survive the app going to the background, photo shrinking, titles, small talk and
// server-resolved images for Intelligent UI cards (no network).
import test from 'node:test';
import assert from 'node:assert/strict';
import { startTurn, getTurn, emit, attach, stopTurn, finishTurn, liveCount } from '../src/chatbot/turns.js';
import { fallbackTitle, isSmallTalk } from '../src/chatbot/engine.js';
import { resolveUiImages } from '../src/chatbot/uifix.js';
import { shrinkImage } from '../src/chatbot/uploads.js';
import { EventEmitter } from 'node:events';

function fakeRes() {
  const r = new EventEmitter();
  r.chunks = []; r.headersSent = false; r.writableEnded = false;
  r.setHeader = () => {}; r.flushHeaders = () => { r.headersSent = true; };
  r.write = (s) => { r.chunks.push(s); return true; };
  r.end = () => { r.writableEnded = true; };
  r.events = () => r.chunks.filter(c => c.startsWith('data:')).map(c => JSON.parse(c.slice(5)));
  return r;
}

test('a detached turn keeps going when the client disconnects, and a new client replays it', () => {
  const t = startTurn('th1', 'u1', { detach: true });
  const a = fakeRes(); attach(t, a);
  emit(t, { t: 'start' }); emit(t, { t: 'text', d: 'Hel' });
  a.emit('close');
  assert.equal(t.stopped, false, 'closing the app must not stop the answer');
  emit(t, { t: 'text', d: 'lo' });
  const b = fakeRes(); attach(getTurn('th1', 'u1'), b, 1);
  assert.deepEqual(b.events().map(e => e.d).filter(Boolean), ['Hel', 'lo']);
  emit(t, { t: 'done', messageId: 'm1' }); finishTurn(t);
  assert.equal(b.writableEnded, true);
  assert.equal(getTurn('th1', 'someone-else'), null, 'other users cannot attach');
});

test('legacy clients still stop an answer by disconnecting; /stop aborts', () => {
  const t = startTurn('th2', 'u2');
  const a = fakeRes(); attach(t, a);
  assert.equal(liveCount('u2'), 1);
  a.emit('close');
  assert.equal(t.stopped, true); assert.equal(t.ac.signal.aborted, true);
  finishTurn(t);
  const t2 = startTurn('th3', 'u2', { detach: true });
  stopTurn(t2); assert.equal(t2.ac.signal.aborted, true); finishTurn(t2);
  assert.equal(liveCount('u2'), 0);
});

test('fallback titles drop filler and keep the topic', () => {
  assert.equal(fallbackTitle('bro mujhe goa trip ka budget plan bana do please'), 'Goa trip ka budget plan bana');
  assert.equal(fallbackTitle('Hi! How do I sort a list in Python?'), 'How do I sort a list');
  assert.equal(fallbackTitle(''), 'New chat');
});

test('small talk is recognised (no follow-up chips or titles for it)', () => {
  for (const s of ['hi', 'Thanks!', 'kya haal hai', 'ok', 'good morning']) assert.ok(isSmallTalk(s), s);
  for (const s of ['hi, explain recursion', 'best phone under 20k']) assert.ok(!isSmallTalk(s), s);
});

test('Intelligent UI cards get real photos filled in by the server', async () => {
  const md = 'Here you go:\n\n```ui\n{"type":"cards","items":[{"title":"A","image":"red phone"},{"title":"B","image":"https://x/y.jpg"}]}\n```\nDone.';
  const out = await resolveUiImages(md, async (q) => `https://img/${q.replace(/ /g, '-')}.jpg`);
  const spec = JSON.parse(out.match(/```ui\n([\s\S]*?)```/)[1]);
  assert.equal(spec.items[0].img, 'https://img/red-phone.jpg');
  assert.equal(spec.items[1].img, undefined);
  assert.ok(out.startsWith('Here you go:') && out.endsWith('Done.'));
  assert.equal(await resolveUiImages('no ui here', async () => 'x'), 'no ui here');
});

test('big photos are shrunk for vision', async () => {
  const sharp = (await import('sharp')).default;
  const big = await sharp({ create: { width: 4000, height: 3000, channels: 3, background: '#3366aa' } }).jpeg({ quality: 100 }).toBuffer();
  const r = await shrinkImage(big, 'image/jpeg');
  const m = await sharp(r.data).metadata();
  assert.equal(r.mime, 'image/jpeg');
  assert.ok(Math.max(m.width, m.height) <= 1600);
});

test('uiHint picks widgets and never throws on plain text', async () => {
  const { uiHint } = await import('../src/chatbot/engine.js');
  assert.equal(uiHint('hello kaise ho'), '');
  assert.match(uiHint('paneer butter masala ki recipe'), /"recipe"/);
  assert.match(uiHint('best phones under 20000'), /"cards"/);
  assert.match(uiHint('flashcards for photosynthesis'), /"flashcards"/);
  assert.equal(uiHint('recipe', true), '');
});
