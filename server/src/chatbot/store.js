// Cairn Chat storage: conversations, messages and binary blobs (generated images, uploaded images).
// Only adds tables; nothing existing is touched. Owner ids are Cairn account ids or anonymous device ids.
import crypto from 'node:crypto';
import { db, now } from '../db.js';
import { supabaseEnabled, putObject, getObject, deleteObjects } from '../supabase.js';

db.exec(`
CREATE TABLE IF NOT EXISTS chat_threads (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL,
  title TEXT NOT NULL DEFAULT 'New chat',
  pinned INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS chat_threads_user ON chat_threads(user_id, updated_at);
CREATE TABLE IF NOT EXISTS chat_messages (
  id TEXT PRIMARY KEY,
  thread_id TEXT NOT NULL,
  user_id TEXT NOT NULL,
  role TEXT NOT NULL,
  content TEXT NOT NULL DEFAULT '',
  meta TEXT NOT NULL DEFAULT '{}',
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS chat_messages_thread ON chat_messages(thread_id, created_at);
CREATE TABLE IF NOT EXISTS chat_blobs (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL,
  thread_id TEXT,
  kind TEXT NOT NULL,
  mime TEXT NOT NULL,
  name TEXT NOT NULL DEFAULT '',
  size INTEGER NOT NULL,
  data BLOB NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS chat_blobs_user ON chat_blobs(user_id, created_at);
`);

// Blobs moved to Supabase Storage keep their row (owner, size, name) with empty data and remote=1.
try { if (!db.prepare('PRAGMA table_info(chat_blobs)').all().some(c => c.name === 'remote')) db.exec('ALTER TABLE chat_blobs ADD COLUMN remote INTEGER NOT NULL DEFAULT 0'); }
catch (e) { if (!/duplicate column/i.test(e.message)) console.warn('[chat] blob migration:', e.message); }

export const rid = (p) => p + crypto.randomBytes(16).toString('base64url');
const parse = (s) => { try { return JSON.parse(s || '{}'); } catch { return {}; } };

export function listThreads(userId, q = '') {
  const rows = q
    ? db.prepare(`SELECT DISTINCT t.id, t.title, t.pinned, t.updated_at FROM chat_threads t LEFT JOIN chat_messages m ON m.thread_id=t.id
                  WHERE t.user_id=? AND (t.title LIKE ? OR m.content LIKE ?) ORDER BY t.pinned DESC, t.updated_at DESC LIMIT 100`).all(userId, `%${q}%`, `%${q}%`)
    : db.prepare('SELECT id, title, pinned, updated_at FROM chat_threads WHERE user_id=? ORDER BY pinned DESC, updated_at DESC LIMIT 300').all(userId);
  return rows.map(r => ({ id: r.id, title: r.title, pinned: !!r.pinned, updatedAt: r.updated_at }));
}
/** The user's other recent chats (last 7 days): title, when, and what they last said, so Cairn can pick up where they left off. */
export function recentChats(userId, exceptId, limit = 5) {
  const since = Date.now() - 7 * 86_400_000;
  return db.prepare(`SELECT t.id, t.title, t.updated_at,
      (SELECT content FROM chat_messages m WHERE m.thread_id=t.id AND m.role='user' AND m.content<>'' ORDER BY m.created_at DESC LIMIT 1) AS last
    FROM chat_threads t WHERE t.user_id=? AND t.id<>? AND t.updated_at>=? ORDER BY t.updated_at DESC LIMIT ?`).all(userId, exceptId || '', since, limit)
    .filter(r => r.last).map(r => ({ title: r.title, at: r.updated_at, last: String(r.last).replace(/\s+/g, ' ').slice(0, 140) }));
}
export function getThread(userId, id) {
  return db.prepare('SELECT * FROM chat_threads WHERE id=? AND user_id=?').get(id, userId) || null;
}
export function createThread(userId, title = 'New chat') {
  const id = rid('c_'); const t = now();
  db.prepare('INSERT INTO chat_threads (id, user_id, title, created_at, updated_at) VALUES (?,?,?,?,?)').run(id, userId, title, t, t);
  return { id, title, pinned: false, updatedAt: t };
}
export function updateThread(userId, id, { title, pinned }) {
  if (title != null) db.prepare('UPDATE chat_threads SET title=? WHERE id=? AND user_id=?').run(String(title).slice(0, 120) || 'New chat', id, userId);
  if (pinned != null) db.prepare('UPDATE chat_threads SET pinned=? WHERE id=? AND user_id=?').run(pinned ? 1 : 0, id, userId);
}
export function touchThread(id) { db.prepare('UPDATE chat_threads SET updated_at=? WHERE id=?').run(now(), id); }
export function deleteThread(userId, id) {
  const t = getThread(userId, id); if (!t) return false;
  db.prepare('DELETE FROM chat_messages WHERE thread_id=?').run(id);
  delBlobs('thread_id=? AND user_id=?', id, userId);
  db.prepare('DELETE FROM chat_threads WHERE id=?').run(id);
  return true;
}
export function deleteAllThreads(userId) {
  const ids = db.prepare('SELECT id FROM chat_threads WHERE user_id=?').all(userId).map(r => r.id);
  for (const id of ids) deleteThread(userId, id);
  return ids.length;
}

/** Account deletion: every chat, photo, memory and setting of the user (chat tables have no foreign keys). */
export function deleteUserData(userId) {
  deleteAllThreads(userId);
  delBlobs('user_id=?', userId);
  for (const t of ['chat_messages', 'chat_threads', 'chat_memory', 'chat_prefs']) try { db.prepare(`DELETE FROM ${t} WHERE user_id=?`).run(userId); } catch {}
}

export function messages(threadId) {
  return db.prepare('SELECT id, role, content, meta, created_at FROM chat_messages WHERE thread_id=? ORDER BY created_at, rowid').all(threadId)
    .map(m => ({ id: m.id, role: m.role, content: m.content, meta: parse(m.meta), createdAt: m.created_at }));
}
export function addMessage(threadId, userId, role, content, meta = {}) {
  const id = rid('m_');
  db.prepare('INSERT INTO chat_messages (id, thread_id, user_id, role, content, meta, created_at) VALUES (?,?,?,?,?,?,?)')
    .run(id, threadId, userId, role, String(content || ''), JSON.stringify(meta), now());
  touchThread(threadId);
  return id;
}
export function getMessage(userId, id) {
  const m = db.prepare('SELECT * FROM chat_messages WHERE id=? AND user_id=?').get(id, userId);
  return m ? { ...m, meta: parse(m.meta) } : null;
}
export function updateMessageMeta(id, meta) { db.prepare('UPDATE chat_messages SET meta=? WHERE id=?').run(JSON.stringify(meta), id); }
/** Drops a message and everything after it (used by "regenerate" and "edit and resend"). */
export function truncateFrom(threadId, messageId) {
  const m = db.prepare('SELECT created_at, rowid FROM chat_messages WHERE id=? AND thread_id=?').get(messageId, threadId);
  if (!m) return false;
  const later = db.prepare('SELECT id, meta FROM chat_messages WHERE thread_id=? AND (created_at>? OR (created_at=? AND rowid>=?))').all(threadId, m.created_at, m.created_at, m.rowid);
  for (const x of later) {
    const meta = parse(x.meta);
    for (const im of meta.images || []) delBlobs('id=?', im.id);
    db.prepare('DELETE FROM chat_messages WHERE id=?').run(x.id);
  }
  return true;
}

const MAX_BLOB = 6 * 1024 * 1024;
const USER_QUOTA = 300 * 1024 * 1024;
export function putBlob(userId, threadId, kind, mime, name, data) {
  if (data.length > MAX_BLOB) throw Object.assign(new Error('File is too large (max 6 MB)'), { status: 413 });
  const used = db.prepare('SELECT COALESCE(SUM(size),0) n FROM chat_blobs WHERE user_id=?').get(userId).n;
  if (used + data.length > USER_QUOTA) {
    // Make room by dropping the oldest blobs first rather than failing the chat.
    const old = db.prepare('SELECT id, size FROM chat_blobs WHERE user_id=? ORDER BY created_at LIMIT 200').all(userId);
    let free = used + data.length - USER_QUOTA;
    for (const o of old) { if (free <= 0) break; delBlobs('id=?', o.id); free -= o.size; }
  }
  const id = rid('b_');
  db.prepare('INSERT INTO chat_blobs (id, user_id, thread_id, kind, mime, name, size, data, created_at) VALUES (?,?,?,?,?,?,?,?,?)')
    .run(id, userId, threadId || null, kind, mime, String(name || '').slice(0, 120), data.length, data, now());
  if (supabaseEnabled()) {
    blobCache.set(id, data);
    putObject(`chat-blobs/${id}`, data, mime)
      .then(() => db.prepare("UPDATE chat_blobs SET data=x'', remote=1 WHERE id=?").run(id))
      .catch(e => console.warn('[chat] blob offload failed (kept in the database):', String(e.message).slice(0, 120)));
  }
  return id;
}
/** Blob row with its bytes (fetched from Supabase Storage when offloaded). Returns null if missing. */
export async function getBlobFull(id) {
  const b = getBlob(id); if (!b) return null;
  if (!b.remote) return b;
  let data = blobCache.get(id);
  if (!data) { data = await getObject(`chat-blobs/${id}`).catch(() => null); if (!data) return null; blobCache.set(id, data); }
  return { ...b, data };
}
export function getBlob(id) { return db.prepare('SELECT * FROM chat_blobs WHERE id=?').get(id) || null; }
function delBlobs(where, ...args) {
  const remote = db.prepare(`SELECT id FROM chat_blobs WHERE remote=1 AND ${where}`).all(...args).map(r => r.id);
  db.prepare(`DELETE FROM chat_blobs WHERE ${where}`).run(...args);
  for (const id of remote) blobCache.delete(id);
  if (remote.length) deleteObjects(remote.map(id => `chat-blobs/${id}`)).catch(() => {});
}
// Recently used photos stay in memory (≤ 48 MB) so a chat full of images doesn't refetch them.
const blobCache = {
  m: new Map(), bytes: 0,
  get(k) { const v = this.m.get(k); if (v) { this.m.delete(k); this.m.set(k, v); } return v; },
  set(k, v) { this.delete(k); this.m.set(k, v); this.bytes += v.length; for (const [x, y] of this.m) { if (this.bytes <= 48 * 1024 * 1024) break; this.m.delete(x); this.bytes -= y.length; } },
  delete(k) { const v = this.m.get(k); if (v) { this.m.delete(k); this.bytes -= v.length; } },
};
export function claimBlob(userId, id, threadId) { db.prepare('UPDATE chat_blobs SET thread_id=? WHERE id=? AND user_id=? AND thread_id IS NULL').run(threadId, id, userId); }

/** Hourly cleanup: uploads never attached to a chat are dropped after a day. */
setInterval(() => {
  try { delBlobs('thread_id IS NULL AND created_at<?', now() - 24 * 3600_000); } catch { /* db busy */ }
}, 3600_000).unref();

// ---------- Memory and personalisation ----------
db.exec(`
CREATE TABLE IF NOT EXISTS chat_memory (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL,
  fact TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS chat_memory_user ON chat_memory(user_id, created_at);
CREATE TABLE IF NOT EXISTS chat_prefs (
  user_id TEXT PRIMARY KEY,
  data TEXT NOT NULL DEFAULT '{}',
  updated_at INTEGER NOT NULL
);
`);
export function memories(userId) { return db.prepare('SELECT id, fact, created_at FROM chat_memory WHERE user_id=? ORDER BY created_at').all(userId).map(r => ({ id: r.id, fact: r.fact, createdAt: r.created_at })); }
export function remember(userId, fact) {
  const f = String(fact || '').replace(/\s+/g, ' ').trim().slice(0, 300);
  if (!f) return null;
  const list = memories(userId);
  if (list.some(m => m.fact.toLowerCase() === f.toLowerCase())) return null;
  if (list.length >= 100) db.prepare('DELETE FROM chat_memory WHERE id=?').run(list[0].id);
  const id = rid('mem_');
  db.prepare('INSERT INTO chat_memory (id, user_id, fact, created_at) VALUES (?,?,?,?)').run(id, userId, f, now());
  return { id, fact: f };
}
export function forget(userId, idOrText) {
  if (idOrText === '*') return db.prepare('DELETE FROM chat_memory WHERE user_id=?').run(userId).changes;
  const byId = db.prepare('DELETE FROM chat_memory WHERE id=? AND user_id=?').run(idOrText, userId).changes;
  if (byId) return byId;
  const q = String(idOrText || '').toLowerCase().trim(); if (q.length < 2) return 0;
  const hits = memories(userId).filter(m => m.fact.toLowerCase().includes(q));
  for (const h of hits) db.prepare('DELETE FROM chat_memory WHERE id=?').run(h.id);
  return hits.length;
}
const PREF_KEYS = { instructions: 1500, about: 1500, language: 20, memory: 0, style: 20, trustedOnly: 0 };
export function prefs(userId) { const r = db.prepare('SELECT data FROM chat_prefs WHERE user_id=?').get(userId); return { memory: true, language: 'auto', style: 'balanced', ...parse(r?.data) }; }
export function setPrefs(userId, patch) {
  const cur = prefs(userId);
  for (const [k, max] of Object.entries(PREF_KEYS)) {
    if (!(k in (patch || {}))) continue;
    cur[k] = k === 'memory' || k === 'trustedOnly' ? !!patch[k] : String(patch[k] ?? '').slice(0, max);
  }
  if (!['auto', 'english', 'hindi', 'hinglish'].includes(cur.language)) cur.language = 'auto';
  if (!['balanced', 'concise', 'detailed'].includes(cur.style)) cur.style = 'balanced';
  db.prepare('INSERT INTO chat_prefs (user_id, data, updated_at) VALUES (?,?,?) ON CONFLICT(user_id) DO UPDATE SET data=excluded.data, updated_at=excluded.updated_at').run(userId, JSON.stringify(cur), now());
  return cur;
}
