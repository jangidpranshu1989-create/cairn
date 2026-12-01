// A reconnecting client sends how many events it has seen; the replay must resume exactly there even after
// the server merged small text events to save memory. Off-by-one here is what made answers vanish.
import test from 'node:test';
import assert from 'node:assert/strict';
import { startTurn, emit, replay, finishTurn } from '../src/chatbot/turns.js';

test('replay resumes at the exact event position after text merging', () => {
  const t = startTurn('thread-replay', 'user-replay');
  try {
    emit(t, { t: 'start' });
    for (let i = 0; i < 1000; i++) emit(t, { t: 'text', d: `w${i} ` });
    emit(t, { t: 'done' });
    assert.equal(t.count, 1002);
    for (const from of [0, 1, 300, 401, 402, 700, 1000, 1001, 1002]) {
      const r = replay(t, from);
      assert.equal(r.length, t.count - from, `length from ${from}`);
      let want = ''; for (let i = Math.max(0, from - 1); i < 1000; i++) want += `w${i} `;
      assert.equal(r.filter(e => e.t === 'text').map(e => e.d).join(''), want, `text from ${from}`);
      if (from < t.count) assert.equal(r[r.length - 1].t, 'done', `done from ${from}`);
    }
  } finally { finishTurn(t); }
});
