// Live turns: an answer keeps generating on the server even when the app goes to the background or loses its
// connection. Every event is kept in order, so a client that comes back re-attaches (GET /threads/:id/live) and
// replays what it missed, then keeps streaming. The finished answer is always saved to the chat.

const live = new Map(); // threadId -> turn
const KEEP_MS = 3 * 60_000; // a finished turn stays replayable for a few minutes
const MAX_MS = 6 * 60_000; // hard cap for one turn

export function startTurn(threadId, userId, { detach = false } = {}) {
  const old = live.get(threadId);
  if (old && !old.done) stopTurn(old);
  // events: the replay log. Each entry remembers its absolute position (seq) so clients can re-attach with
  // ?from=<number of events they received>, even after long answers have had their text chunks merged.
  const t = { threadId, userId, events: [], count: 0, subs: new Set(), ac: new AbortController(), done: false, stopped: false, detach, startedAt: Date.now(), messageId: null };
  t.cap = setTimeout(() => stopTurn(t), MAX_MS); t.cap.unref?.();
  // Heartbeat for the whole turn (including the slow tail: suggestions, title, memory), so proxies and phones never
  // drop an idle stream while Cairn is still working.
  t.beat = setInterval(() => ping(t), 12_000); t.beat.unref?.();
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
  const seq = t.count++;
  const last = t.events[t.events.length - 1];
  if (ev.t === 'text' && last && last.ev.t === 'text' && t.events.length > 400) {
    // Long answers: merge text chunks in the replay log so it stays small (live listeners still get every chunk).
    // The merged entry keeps each chunk's length so a replay can start exactly at any original event.
    last.ev = { t: 'text', d: last.ev.d + ev.d }; last.lens.push(String(ev.d || '').length);
  } else t.events.push({ seq, ev, lens: ev.t === 'text' ? [String(ev.d || '').length] : null });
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
  for (const ev of replay(t, from)) res.write(`data: ${JSON.stringify(ev)}\n\n`);
  if (t.done) { res.end(); return; }
  t.subs.add(res);
  res.on('close', () => {
    t.subs.delete(res);
    // Older clients stop an answer by closing the connection; new clients send detach:true and use /stop.
    if (!t.detach && !t.done && !t.subs.size) stopTurn(t);
  });
}

/** Events from absolute position [from] on. A merged text entry that straddles [from] is cut to the missing part,
 *  and still counts as one event per original chunk so the client's counter stays in step. */
export function replay(t, from = 0) {
  const out = [];
  for (const e of t.events) {
    const n = e.lens ? e.lens.length : 1;
    if (e.seq + n <= from) continue;
    if (e.seq >= from || !e.lens) { pushN(out, e.ev, n); continue; }
    const skip = from - e.seq;
    const cut = e.lens.slice(0, skip).reduce((a, b) => a + b, 0);
    pushN(out, { t: 'text', d: e.ev.d.slice(cut) }, n - skip);
  }
  return out;
}
// A merged chunk is sent as one text event plus empty ones, so "events received" on the client matches seq here.
function pushN(out, ev, n) { out.push(ev); for (let i = 1; i < n; i++) out.push({ t: 'text', d: '' }); }

export function stopTurn(t) {
  if (t.done || t.stopped) return;
  t.stopped = true;
  t.ac.abort();
}

export function finishTurn(t) {
  t.done = true;
  clearTimeout(t.cap); clearInterval(t.beat);
  for (const r of t.subs) if (!r.writableEnded) r.end();
  t.subs.clear();
  setTimeout(() => { if (live.get(t.threadId) === t) live.delete(t.threadId); }, KEEP_MS).unref?.();
}
