import express from 'express';
import { z } from 'zod';
import crypto from 'node:crypto';
import { db, now, audit } from './db.js';
import bcrypt from 'bcryptjs';
import { requireAuth, recentlyAuthed } from './auth.js';
import { notify } from './hub.js';

/**
 * Zero-knowledge, item-level sync (Chrome-sync style) for bookmarks, history, open tabs, settings, profile,
 * passwords and passkeys.
 *
 * - Every item is AES-256-GCM encrypted on the device with a random 256-bit vault key. The vault key itself is
 *   stored here only in wrapped form (encrypted with a key derived from the user's password on the device),
 *   so the server can never read any synced data.
 * - Each change bumps a per-user revision counter. Clients pull `?since=<rev>` and push batches; conflicts are
 *   resolved last-writer-wins on the client-supplied `updatedAt`, which is what Chrome does for most types.
 * - After a push, other online devices get a `sync_changed` WebSocket message and pull immediately.
 */
export const syncRouter = express.Router();
const KINDS = ['bookmarks', 'history', 'tabs', 'settings', 'profile', 'passwords', 'passkeys', 'trackers', 'readlater', 'cards', 'addresses'];
const MAX_ITEMS = { history: 5000, tabs: 400 };

const meta = (uid) => db.prepare('SELECT * FROM sync_meta WHERE user_id=?').get(uid)
  || (db.prepare('INSERT INTO sync_meta (user_id, rev) VALUES (?,0)').run(uid), db.prepare('SELECT * FROM sync_meta WHERE user_id=?').get(uid));

// Wrapped vault key (ciphertext). First device to sign in creates it; others download and unwrap locally.
syncRouter.get('/key', requireAuth, (req, res) => {
  const m = meta(req.user.id);
  res.json({ wrappedKey: m.wrapped_key || null, salt: m.key_salt || null, kdf: m.kdf || null, rev: m.rev });
});
syncRouter.put('/key', requireAuth, async (req, res) => {
  const p = z.object({ wrappedKey: z.string().min(20).max(2000), salt: z.string().max(200), kdf: z.string().max(200), replace: z.boolean().default(false), kcv: z.string().min(20).max(100).optional(), password: z.string().max(500).optional() }).safeParse(req.body);
  if (!p.success) return res.status(400).json({ error: 'invalid key' });
  const m = meta(req.user.id);
  if (m.wrapped_key && !p.data.replace) return res.status(409).json({ error: 'key exists', wrappedKey: m.wrapped_key, salt: m.key_salt, kdf: m.kdf });
  // Replacing wipes every synced item, so it needs the account password or a real sign-in from the last 10 minutes
  // (as right after a password reset), not just any access token.
  if (m.wrapped_key && p.data.replace && !recentlyAuthed(req)) {
    const u = db.prepare('SELECT password_hash FROM users WHERE id=?').get(req.user.id);
    const ok = u?.password_hash && p.data.password && await bcrypt.compare(p.data.password, u.password_hash);
    if (!ok) return res.status(401).json({ error: 'Please sign in again to reset sync', reauth: true });
  }
  db.prepare('UPDATE sync_meta SET wrapped_key=?, key_salt=?, kdf=?, kcv=? WHERE user_id=?').run(p.data.wrappedKey, p.data.salt, p.data.kdf, p.data.kcv || null, req.user.id);
  // Replacing the key (password reset without the old password) makes old ciphertext unreadable; wipe it.
  if (m.wrapped_key && p.data.replace) db.prepare('DELETE FROM sync_items WHERE user_id=?').run(req.user.id);
  audit(req.user.id, p.data.replace ? 'sync_key_replaced' : 'sync_key_created');
  res.json({ ok: true });
});

// Re-wrap the SAME vault key under a different secret (e.g. turning a custom sync passphrase on or off).
// Nothing is deleted. The caller proves it holds the vault key with kcv = HMAC(vaultKey, "cairn-kcv"), which the
// server only compares (trust-on-first-use for accounts created before 2.3). The server never learns the key.
syncRouter.post('/key/rewrap', requireAuth, (req, res) => {
  const p = z.object({ wrappedKey: z.string().min(20).max(2000), salt: z.string().max(200), kdf: z.string().max(200), expect: z.string().max(2000), kcv: z.string().min(20).max(100) }).safeParse(req.body);
  if (!p.success) return res.status(400).json({ error: 'invalid key' });
  const m = meta(req.user.id);
  if (!m.wrapped_key) return res.status(404).json({ error: 'no key yet' });
  if (m.wrapped_key !== p.data.expect) return res.status(409).json({ error: 'key changed on another device, sync and try again' });
  if (m.kcv && !safeEq(m.kcv, p.data.kcv)) return res.status(403).json({ error: 'this device does not hold the sync key' });
  db.prepare('UPDATE sync_meta SET wrapped_key=?, key_salt=?, kdf=?, kcv=? WHERE user_id=?').run(p.data.wrappedKey, p.data.salt, p.data.kdf, p.data.kcv, req.user.id);
  audit(req.user.id, /passphrase/.test(p.data.kdf) ? 'sync_passphrase_set' : 'sync_passphrase_removed');
  res.json({ ok: true });
});
function safeEq(a, b) { const x = Buffer.from(String(a)), y = Buffer.from(String(b)); return x.length === y.length && crypto.timingSafeEqual(x, y); }

syncRouter.get('/changes', requireAuth, (req, res) => {
  const since = Math.max(0, Number(req.query.since) || 0);
  const limit = Math.min(2000, Math.max(1, Number(req.query.limit) || 1000));
  const rows = db.prepare('SELECT kind, item_id, rev, updated_at, deleted, ciphertext FROM sync_items WHERE user_id=? AND rev>? ORDER BY rev LIMIT ?').all(req.user.id, since, limit);
  const m = meta(req.user.id);
  res.json({ rev: m.rev, more: rows.length === limit, items: rows.map(r => ({ kind: r.kind, id: r.item_id, rev: r.rev, updatedAt: r.updated_at, deleted: !!r.deleted, data: r.deleted ? null : r.ciphertext })) });
});

const itemS = z.object({ kind: z.enum(KINDS), id: z.string().min(8).max(128), updatedAt: z.number().int().nonnegative(), deleted: z.boolean().default(false), data: z.string().max(200_000).nullable().optional() });
syncRouter.post('/changes', requireAuth, express.json({ limit: '20mb' }), (req, res) => {
  const p = z.object({ items: z.array(itemS).max(2000) }).safeParse(req.body);
  if (!p.success) return res.status(400).json({ error: p.error.issues[0].message });
  const uid = req.user.id; let applied = 0, rejected = 0;
  const tx = db.transaction(() => {
    let rev = meta(uid).rev;
    const get = db.prepare('SELECT updated_at FROM sync_items WHERE user_id=? AND kind=? AND item_id=?');
    const put = db.prepare(`INSERT INTO sync_items (user_id, kind, item_id, rev, updated_at, deleted, ciphertext, device_id) VALUES (?,?,?,?,?,?,?,?)
      ON CONFLICT(user_id, kind, item_id) DO UPDATE SET rev=excluded.rev, updated_at=excluded.updated_at, deleted=excluded.deleted, ciphertext=excluded.ciphertext, device_id=excluded.device_id`);
    const t = now() + 5 * 60_000; // tolerate small clock skew, refuse far-future timestamps that would win forever
    for (const it of p.data.items) {
      const cur = get.get(uid, it.kind, it.id);
      if ((cur && cur.updated_at > it.updatedAt) || it.updatedAt > t || (!it.deleted && !it.data)) { rejected++; continue; }
      put.run(uid, it.kind, it.id, ++rev, it.updatedAt, it.deleted ? 1 : 0, it.deleted ? null : it.data, req.user.deviceId);
      applied++;
    }
    db.prepare('UPDATE sync_meta SET rev=? WHERE user_id=?').run(rev, uid);
    // Cap unbounded kinds (oldest first); tombstones older than 60 days are dropped.
    for (const [k, n] of Object.entries(MAX_ITEMS))
      db.prepare(`DELETE FROM sync_items WHERE user_id=? AND kind=? AND item_id IN (SELECT item_id FROM sync_items WHERE user_id=? AND kind=? ORDER BY updated_at DESC LIMIT -1 OFFSET ?)`).run(uid, k, uid, k, n);
    db.prepare('DELETE FROM sync_items WHERE user_id=? AND deleted=1 AND updated_at<?').run(uid, now() - 60 * 86_400_000);
    return rev;
  });
  const rev = tx();
  if (applied) notify(uid, { type: 'sync_changed', rev, from: req.user.deviceId || null });
  res.json({ ok: true, rev, applied, rejected });
});

syncRouter.delete('/', requireAuth, (req, res) => {
  db.prepare('DELETE FROM sync_items WHERE user_id=?').run(req.user.id);
  db.prepare('DELETE FROM sync_meta WHERE user_id=?').run(req.user.id);
  audit(req.user.id, 'sync_reset');
  notify(req.user.id, { type: 'sync_changed', rev: 0, reset: true });
  res.json({ ok: true });
});
