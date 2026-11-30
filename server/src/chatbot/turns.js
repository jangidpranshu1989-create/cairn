// Live turns: an answer keeps generating on the server even when the app goes to the background or loses its
// connection. Every event is kept in order, so a client that comes back re-attaches (GET /threads/:id/live) and
// replays what it missed, then keeps streaming. The finished answer is always saved to the chat.

const live = new Map(); // threadId -> turn
const KEEP_MS = 3 * 60_000; // a finished turn stays replayable for a few minutes
const MAX_MS = 6 * 60_000; // hard cap for one turn

export function startTurn(threadId, userId, { detach = false } = {}) {
  const old = live.get(threadId);
  if (old && !old.done) stopTurn(old);
  const t = { threadId, userId, events: [], subs: new Set(), ac: new AbortController(), done: false, stopped: false, detach, startedAt: Date.now(), messageId: null };
  t.cap = setTimeout(() => stopTurn(t), MAX_MS); t.cap.unref?.();
  live.set(threadId, t);
  return t;
}

export function getTurn(threadId, userId) {
  const t = live.get(threadId);
  return t && t.userId === userId ? t : null;
}

export function liveCount(userId) {
  let n = 0;
  for (const t of live.values()) if (!t.done && t.userId === userId) n++;
  return n;
}

export function emit(t, ev) {
  if (ev.t === 'text' && t.events.length && t.events[t.events.length - 1].t === 'text' && t.events.length > 400) {
    // Long answers: merge text chunks in the replay log so it stays small (live listeners still get every chunk).
    t.events[t.events.length - 1] = { t: 'text', d: t.events[t.events.length - 1].d + ev.d };
  } else t.events.push(ev);
  const line = `data: ${JSON.stringify(ev)}\n\n`;
  for (const r of t.subs) if (!r.writableEnded) r.write(line);
}

export function ping(t) { for (const r of t.subs) if (!r.writableEnded) r.write(': ping\n\n'); }

/** Streams a turn to res: replays events from index [from], then follows live until the turn ends. */
export function attach(t, res, from = 0) {
  if (!res.headersSent) {
    res.setHeader('Content-Type', 'text/event-stream; charset=utf-8');
    res.setHeader('Cache-Control', 'no-cache, no-transform');
    res.setHeader('X-Accel-Buffering', 'no');
    res.flushHeaders?.();
  }
  for (const ev of t.events.slice(Math.max(0, from))) res.write(`data: ${JSON.stringify(ev)}\n\n`);
  if (t.done) { res.end(); return; }
  t.subs.add(res);
  res.on('close', () => {
    t.subs.delete(res);
    // Older clients stop an answer by closing the connection; new clients send detach:true and use /stop.
    if (!t.detach && !t.done && !t.subs.size) stopTurn(t);
  });
}

export function stopTurn(t) {
  if (t.done || t.stopped) return;
  t.stopped = true;
  t.ac.abort();
}

export function finishTurn(t) {
  t.done = true;
  clearTimeout(t.cap);
  for (const r of t.subs) if (!r.writableEnded) r.end();
  t.subs.clear();
  setTimeout(() => { if (live.get(t.threadId) === t) live.delete(t.threadId); }, KEEP_MS).unref?.();
}
