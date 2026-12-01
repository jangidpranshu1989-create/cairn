// Cairn Chat API: /api/chatbot/*
import express from 'express';
import crypto from 'node:crypto';
import multer from 'multer';
import rateLimit from 'express-rate-limit';
import { db, now, audit } from '../db.js';
import { config } from '../config.js';
import { requireAuth, issueTokens, publicUser } from '../auth.js';
import { aiAuth, quota } from '../ai.js';
import * as store from './store.js';
import { runTurn } from './engine.js';
import { startTurn, getTurn, attach, emit, stopTurn, finishTurn, liveCount } from './turns.js';
import { render } from './files.js';
import { readUpload, speechToText, cleanTranscript, MAX_UPLOAD } from './uploads.js';
import os from 'node:os';
import fsp from 'node:fs/promises';
import { readPage, trending, hostOf } from './live.js';
import { elevenSTT } from './eleven.js';
import { synthesize } from './speech.js';
import { clientResult } from './clientbridge.js';
import { Readable } from 'node:stream';

export const chatbotRouter = express.Router();
// Uploads stream to a temp file (not RAM) so 100 MB files don't strain the server; they're deleted right after reading.
const upload = multer({ dest: os.tmpdir(), limits: { fileSize: MAX_UPLOAD, files: 1 } });
const sttUpload = multer({ storage: multer.memoryStorage(), limits: { fileSize: 25 * 1024 * 1024, files: 1 } });
const tooBig = (mw, msg) => (req, res, next) => mw(req, res, (e) => (e ? res.status(e.code === 'LIMIT_FILE_SIZE' ? 413 : 400).json({ error: e.code === 'LIMIT_FILE_SIZE' ? msg : 'Upload failed' }) : next()));
const sha256 = (s) => crypto.createHash('sha256').update(s).digest('hex');

// Who is chatting: a Cairn Account (with name) or an anonymous guest device token.
function who(req) {
  if (req.user.anon) return { id: req.user.id, anon: true, name: '' };
  const u = db.prepare('SELECT name FROM users WHERE id=?').get(req.user.id);
  return { id: req.user.id, anon: false, name: String(u?.name || '').trim().split(/\s+/)[0] || '' };
}
const ownThread = (req, res) => {
  const t = store.getThread(req.user.id, req.params.id);
  if (!t) { res.status(404).json({ error: 'Chat not found' }); return null; }
  return t;
};
const pubMeta = (meta) => ({ ...meta, files: (meta.files || []).map(({ spec, ...f }) => f) });

chatbotRouter.get('/status', (_req, res) => res.json({
  ok: true,
  ai: !!(config.groqKey || config.nvidiaKey || config.geminiKey || config.openrouterKey || config.freeFallback),
  images: config.pollinationsKey || config.nvidiaKey || config.geminiKey ? 'server' : 'browser',
  voice: !!(config.groqKey || config.elevenKey),
  // Cloud voice is always on: ElevenLabs when configured, Google's keyless voice otherwise.
  tts: config.elevenKey ? 'elevenlabs' : 'google',
}));

// Live "what's happening" cards for the home screen (public, cached for 10 minutes).
chatbotRouter.get('/live', async (req, res) => {
  try { res.set('Cache-Control', 'public, max-age=300'); res.json({ items: await trending(['IN', 'US', 'GB', 'HI'].includes(req.query.region) ? req.query.region : 'IN') }); }
  catch { res.json({ items: [] }); }
});

// ---------- Conversations ----------
chatbotRouter.get('/threads', aiAuth, (req, res) => res.json({ threads: store.listThreads(req.user.id, String(req.query.q || '').slice(0, 100)) }));
chatbotRouter.post('/threads', aiAuth, (req, res) => res.json({ thread: store.createThread(req.user.id) }));
chatbotRouter.get('/threads/:id', aiAuth, (req, res) => {
  const t = ownThread(req, res); if (!t) return;
  res.json({ thread: { id: t.id, title: t.title, pinned: !!t.pinned, updatedAt: t.updated_at }, messages: store.messages(t.id).map(m => ({ ...m, meta: pubMeta(m.meta) })) });
});
chatbotRouter.patch('/threads/:id', aiAuth, (req, res) => {
  const t = ownThread(req, res); if (!t) return;
  store.updateThread(req.user.id, t.id, { title: req.body?.title, pinned: req.body?.pinned });
  res.json({ ok: true });
});
chatbotRouter.delete('/threads/:id', aiAuth, (req, res) => { const lt = getTurn(req.params.id, req.user.id); if (lt) stopTurn(lt); res.json({ ok: store.deleteThread(req.user.id, req.params.id) }); });
chatbotRouter.delete('/threads', aiAuth, (req, res) => res.json({ ok: true, deleted: store.deleteAllThreads(req.user.id) }));

// ---------- Sending a message (streams Server-Sent Events) ----------
// Pages shared from the browser live in the challenges table (30 minutes), so they survive restarts and snapshots.
const pages = {
  set(id, v) { db.prepare('INSERT OR REPLACE INTO challenges (key, value, expires_at) VALUES (?,?,?)').run(`page:${id}`, JSON.stringify(v), now() + 30 * 60_000); },
  get(id) {
    const row = db.prepare('SELECT value, expires_at FROM challenges WHERE key=?').get(`page:${String(id).slice(0, 80)}`);
    if (!row || row.expires_at < now()) return null;
    try { return JSON.parse(row.value); } catch { return null; }
  },
};

chatbotRouter.post('/threads/:id/messages', aiAuth, quota, async (req, res) => {
  const t = ownThread(req, res); if (!t) return;
  const b = req.body || {};
  const running = getTurn(t.id, req.user.id);
  if (liveCount(req.user.id) - (running && !running.done ? 1 : 0) >= 3) return res.status(429).json({ error: 'Three answers are already being written. Wait for one to finish.', code: 'busy' });
  const user = who(req);
  let text = String(b.text || '').slice(0, 60_000);
  let attachments = []; let page = null; let userMessageId = null;

  if (b.regenerate) {
    // Re-answer the last user message: drop the old answer (and anything after it), keep the question.
    const list = store.messages(t.id);
    const idx = list.findIndex(m => m.id === b.regenerate);
    const q = idx > 0 ? list.slice(0, idx).reverse().find(m => m.role === 'user') : null;
    if (!q) return res.status(400).json({ error: 'Nothing to regenerate' });
    store.truncateFrom(t.id, b.regenerate);
    userMessageId = q.id; text = q.content; attachments = q.meta.attachments || []; page = q.meta.page || null;
  } else {
    if (b.editFrom) { if (!store.getMessage(req.user.id, b.editFrom)) return res.status(404).json({ error: 'Message not found' }); store.truncateFrom(t.id, b.editFrom); }
    for (const a of (Array.isArray(b.attachments) ? b.attachments : []).slice(0, 6)) {
      if (a?.kind === 'image' && typeof a.id === 'string') {
        const blob = store.getBlob(a.id);
        if (blob && blob.user_id === req.user.id && blob.kind === 'upload') { store.claimBlob(req.user.id, a.id, t.id); attachments.push({ kind: 'image', id: a.id, name: blob.name, mime: blob.mime }); }
      } else if (a?.kind === 'text') attachments.push({ kind: 'text', name: String(a.name || 'file').slice(0, 140), text: String(a.text || '').slice(0, 80_000),
        ...(a.note ? { note: String(a.note).slice(0, 400) } : {}), ...(a.fileKind ? { fileKind: String(a.fileKind).slice(0, 20) } : {}),
        ...(Number.isFinite(a.size) ? { size: Math.max(0, Math.round(a.size)) } : {}), ...(Number.isFinite(a.duration) ? { duration: Math.max(0, Math.round(a.duration)) } : {}) });
    }
    if (b.contextId) {
      const p = pages.get(String(b.contextId));
      if (p && p.userId === req.user.id) page = { url: p.url, title: p.title, text: p.text, selection: p.selection };
    } else if (b.page?.url) {
      try { const p = await readPage(String(b.page.url), 24_000); page = { url: p.url, title: p.title || hostOf(p.url), text: p.text }; }
      catch (e) { return res.status(400).json({ error: `Couldn't open that link: ${String(e.message).slice(0, 120)}` }); }
    }
    if (!text.trim() && !attachments.length) return res.status(400).json({ error: 'Type a message' });
    if (!text.trim()) text = attachments.some(a => a.kind === 'image') ? 'What is in this image?' : attachments.length && attachments.every(a => a.fileKind === 'voice') ? (attachments[0].text || '(voice message)') : 'Please look at this file.';
    userMessageId = store.addMessage(t.id, req.user.id, 'user', text, { attachments: attachments.map(a => (a.kind === 'image' ? a : { ...a })), page: page ? { ...page, text: String(page.text || '').slice(0, 40_000) } : undefined });
  }
  // Images go to the vision model as data; only the current message's images are sent.
  const full = (await Promise.all(attachments.map(async a => (a.kind === 'image' ? { ...a, data: (await store.getBlobFull(a.id))?.data } : a)))).filter(a => a.kind !== 'image' || a.data);

  const turn = startTurn(t.id, req.user.id, { detach: b.detach === true });
  emit(turn, { t: 'start', threadId: t.id, userMessageId });
  attach(turn, res);
  const c = b.client || {};
  try {
    await runTurn(turn, {
      user, thread: { id: t.id, title: t.title }, userMessageId, text, attachments: full, page, prefs: store.prefs(req.user.id), voice: b.voice === true,
      client: { tz: String(c.tz || '').slice(0, 60), country: /^[A-Z]{2}$/.test(c.country) ? c.country : 'IN', inCairn: !!c.inCairn, browser: c.browser === true },
    });
  } catch (e) {
    console.warn('[chat] turn crashed:', String(e?.message || e).slice(0, 200));
    emit(turn, { t: 'error', message: 'Cairn could not finish this answer. Please try again.' });
    emit(turn, { t: 'done', messageId: null });
  } finally { finishTurn(turn); }
});

// A live (or just finished) answer: is one running, and re-attach to it from event [from].
chatbotRouter.get('/threads/:id/live', aiAuth, (req, res) => {
  const t = ownThread(req, res); if (!t) return;
  const turn = getTurn(t.id, req.user.id);
  if (req.query.status === '1') return res.json(turn ? { live: !turn.done, events: turn.count, messageId: turn.messageId, startedAt: turn.startedAt } : { live: false });
  if (!turn) return res.status(404).json({ error: 'No answer in progress' });
  attach(turn, res, Math.max(0, parseInt(req.query.from, 10) || 0));
});
// Stop the answer that's being written (the app may have been closed in between).
chatbotRouter.post('/threads/:id/stop', aiAuth, (req, res) => {
  const t = ownThread(req, res); if (!t) return;
  const turn = getTurn(t.id, req.user.id);
  if (turn) stopTurn(turn);
  res.json({ ok: true, stopped: !!turn && !turn.done });
});

// ---------- Uploads ----------
// Any file up to 100 MB: images for vision; documents, slides, sheets, code and archives as text; audio/video transcribed.
chatbotRouter.post('/upload', aiAuth, rateLimit({ windowMs: 60_000, limit: 30, standardHeaders: true, legacyHeaders: false }), tooBig(upload.single('file'), 'Files can be up to 100 MB'), async (req, res) => {
  const f = req.file; if (!f) return res.status(400).json({ error: 'No file' });
  try {
    const r = await readUpload(f);
    if (r.kind === 'image') {
      const id = store.putBlob(req.user.id, null, 'upload', r.mime, r.name, r.data);
      return res.json({ kind: 'image', id, name: r.name, mime: r.mime, size: r.size, src: `blob/${id}` });
    }
    if (req.body?.voice === '1') r.fileKind = 'voice';
    if (req.body?.duration) r.duration = Math.round(Number(req.body.duration)) || undefined;
    res.json(r);
  } catch (e) {
    console.warn('[chat] upload failed:', String(e.message).slice(0, 160));
    res.status(e.status === 413 ? 413 : 422).json({ error: e.status === 413 ? e.message : "Couldn't read this file" });
  } finally { fsp.unlink(f.path).catch(() => {}); }
});

// The Cairn browser's answer to a search/browse request it ran on the user's phone during an answer.
chatbotRouter.post('/client/:id', aiAuth, rateLimit({ windowMs: 60_000, limit: 240, standardHeaders: true, legacyHeaders: false }), (req, res) => {
  res.status(clientResult(req.user.id, req.params.id, req.body) ? 204 : 404).end();
});

// Cairn Live: one spoken turn (a short WAV/M4A clip) to text. Quiet or noisy clips come back as ''.
// Natural voice (ElevenLabs): streams MP3 for one sentence or reply. Clients fall back to the phone's voice on 503.
chatbotRouter.post('/tts', aiAuth, rateLimit({ windowMs: 60_000, limit: 150, standardHeaders: true, legacyHeaders: false }), async (req, res) => {
  const ac = new AbortController();
  res.on('close', () => { if (!res.writableEnded) ac.abort(); });
  try {
    const out = await synthesize(req.body?.text, { lang: typeof req.body?.lang === 'string' ? req.body.lang.slice(0, 12) : undefined, voice: req.body?.voice, signal: ac.signal });
    res.set({ 'Content-Type': 'audio/mpeg', 'Cache-Control': 'no-store', 'X-Voice': out.provider });
    if (out.stream) Readable.fromWeb(out.stream).on('error', () => res.end()).pipe(res);
    else res.end(out.buffer);
  } catch (e) {
    if (ac.signal.aborted) return;
    if (e.status === 400) return res.status(400).json({ error: 'text required' });
    console.warn('[chat] tts failed:', e.status || '', String(e.message).slice(0, 200));
    res.status(503).json({ error: 'Voice unavailable', code: 'tts_failed' });
  }
});

chatbotRouter.post('/stt', aiAuth, rateLimit({ windowMs: 60_000, limit: 50, standardHeaders: true, legacyHeaders: false }), tooBig(sttUpload.single('audio'), 'Clip too long'), async (req, res) => {
  if (!req.file) return res.status(400).json({ error: 'audio required' });
  if (!config.groqKey && !config.elevenKey) return res.status(503).json({ error: 'Voice needs a Groq or ElevenLabs API key on the server', code: 'no_stt' });
  try {
    const lang = /^(en|hi)$/.test(req.body?.language) ? req.body.language : undefined;
    if (!config.groqKey) return res.json({ text: cleanTranscript(await elevenSTT(new Blob([req.file.buffer], { type: req.file.mimetype || 'audio/wav' }), req.file.originalname || 'turn.wav', lang)) });
    const text = await speechToText(new Blob([req.file.buffer], { type: req.file.mimetype || 'audio/wav' }), req.file.originalname || 'turn.wav', { language: lang });
    res.json({ text });
  } catch (e) { console.warn('[chat] stt failed:', e.status || '', String(e.message).slice(0, 200)); res.status(502).json({ error: "Couldn't hear that. Try again." }); }
});

// Generated and uploaded images. The id is a 128-bit random capability, so <img> tags work without auth headers.
chatbotRouter.get('/blob/:id', async (req, res) => {
  const b = /^b_[A-Za-z0-9_-]{20,}$/.test(req.params.id) ? await store.getBlobFull(req.params.id) : null;
  if (!b) return res.status(404).json({ error: 'Not found' });
  res.set({ 'Content-Type': b.mime, 'Cache-Control': 'private, max-age=31536000, immutable', 'Content-Disposition': `inline; filename="${encodeURIComponent(b.name || 'image')}"`, 'Content-Security-Policy': "default-src 'none'; style-src 'unsafe-inline'", 'Cross-Origin-Resource-Policy': 'same-origin' });
  res.send(b.data);
});

// Files are rendered on download from the spec stored with the message (message id + file id are both random).
// Built files are cached (small LRU) so repeated downloads/previews don't re-render documents every time.
const fileCache = new Map(); // key -> { out, size }
let fileCacheBytes = 0;
const FILE_CACHE_MAX = 64 * 1024 * 1024;
async function renderCached(key, spec) {
  const hit = fileCache.get(key);
  if (hit) { fileCache.delete(key); fileCache.set(key, hit); return hit.out; }
  const out = await render(spec);
  const size = out.buffer?.length || 0;
  if (size < FILE_CACHE_MAX / 4) {
    fileCache.set(key, { out, size }); fileCacheBytes += size;
    for (const [k, v] of fileCache) { if (fileCacheBytes <= FILE_CACHE_MAX) break; fileCache.delete(k); fileCacheBytes -= v.size; }
  }
  return out;
}
chatbotRouter.get('/file/:mid/:fid', rateLimit({ windowMs: 60_000, limit: 40, standardHeaders: true, legacyHeaders: false }), async (req, res) => {
  const m = /^m_[A-Za-z0-9_-]{20,}$/.test(req.params.mid) ? db.prepare('SELECT meta FROM chat_messages WHERE id=?').get(req.params.mid) : null;
  let meta = {}; try { meta = JSON.parse(m?.meta || '{}'); } catch {}
  const f = (meta.files || []).find(x => x.id === req.params.fid);
  if (!f) return res.status(404).json({ error: 'File not found' });
  try {
    const out = await renderCached(`${req.params.mid}/${req.params.fid}`, f.spec);
    const inline = req.query.view === '1' && ['pdf'].includes(f.format);
    res.set({ 'Content-Type': out.mime, 'Content-Disposition': `${inline ? 'inline' : 'attachment'}; filename="${out.name.replace(/[^\x20-\x7e]/g, '_').replace(/"/g, '')}"; filename*=UTF-8''${encodeURIComponent(out.name)}`, 'Cache-Control': 'private, max-age=3600', 'Content-Security-Policy': "default-src 'none'; style-src 'unsafe-inline'; img-src data:" });
    res.send(out.buffer);
  } catch (e) { console.warn('[chat] render failed:', String(e.message).slice(0, 200)); res.status(500).json({ error: "Couldn't build this file" }); }
});

// ---------- Browser integration ----------
// The Cairn browser hands the page you're on to Cairn Chat: it posts the page here and opens the chat with the id.
chatbotRouter.post('/context', aiAuth, rateLimit({ windowMs: 60_000, limit: 30, standardHeaders: true, legacyHeaders: false }), (req, res) => {
  const b = req.body || {};
  const url = String(b.url || '').slice(0, 2000);
  if (url && !/^https?:\/\//i.test(url)) return res.status(400).json({ error: 'Only web pages can be shared' });
  const id = 'ctx_' + crypto.randomBytes(16).toString('base64url');
  pages.set(id, { userId: req.user.id, url, title: String(b.title || '').slice(0, 300), text: String(b.text || '').slice(0, 60_000), selection: String(b.selection || '').slice(0, 8000), t: Date.now() });
  res.json({ id, expiresIn: 1800 });
});

chatbotRouter.get('/context/:id', aiAuth, (req, res) => {
  const p = pages.get(req.params.id);
  if (!p || p.userId !== req.user.id) return res.status(404).json({ error: 'This page is no longer available. Ask again from the browser.' });
  res.json({ url: p.url, title: p.title, hasSelection: !!p.selection });
});

// One-time sign-in link so the browser can open Cairn Chat already signed in (same idea as the passkey setup link):
// the code travels in the URL fragment, works once, expires in 2 minutes and keeps the original sign-in time.
chatbotRouter.post('/link', requireAuth, (req, res) => {
  const code = crypto.randomBytes(24).toString('base64url');
  const authAt = db.prepare('SELECT auth_at FROM sessions WHERE id=?').get(req.user.sid)?.auth_at || 0;
  db.prepare('INSERT OR REPLACE INTO challenges (key, value, expires_at) VALUES (?,?,?)').run(`chat:${code}`, `${req.user.id}|${authAt}`, now() + 2 * 60_000);
  const q = new URLSearchParams();
  if (typeof req.body?.contextId === 'string' && /^ctx_[A-Za-z0-9_-]{10,40}$/.test(req.body.contextId)) q.set('ctx', req.body.contextId);
  if (typeof req.body?.prompt === 'string' && req.body.prompt.trim()) q.set('q', req.body.prompt.slice(0, 500));
  q.set('from', ['desktop', 'android'].includes(req.body?.from) ? req.body.from : 'app');
  res.json({ url: `${config.publicUrl.replace(/\/$/, '')}/chat/?${q}#code=${code}`, expiresIn: 120 });
});
chatbotRouter.post('/link/redeem', rateLimit({ windowMs: 60_000, limit: 20, standardHeaders: true, legacyHeaders: false }), (req, res) => {
  const code = String(req.body?.code || '');
  const row = code.length >= 20 && code.length <= 64 ? db.prepare('SELECT value, expires_at FROM challenges WHERE key=?').get(`chat:${code}`) : null;
  if (row) db.prepare('DELETE FROM challenges WHERE key=?').run(`chat:${code}`);
  if (!row || row.expires_at < now()) return res.status(400).json({ error: 'This link has expired. Open Cairn Chat again from the browser.' });
  const [userId, at] = String(row.value).split('|');
  const u = db.prepare('SELECT * FROM users WHERE id=?').get(userId);
  if (!u) return res.status(404).json({ error: 'Account not found' });
  audit(u.id, 'chat_link');
  res.json({ user: publicUser(u), ...issueTokens(u.id, { userAgent: req.get('user-agent'), ip: req.ip, authAt: Number(at) || 0 }) });
});

// Guest chats move into your account when you sign in.
chatbotRouter.post('/claim', requireAuth, (req, res) => {
  const [aid, secret] = String(req.body?.guest || '').split('.');
  const d = aid?.startsWith('anon_') ? db.prepare('SELECT token_hash FROM anon_devices WHERE id=?').get(aid) : null;
  if (!d || !secret || d.token_hash !== sha256(secret)) return res.status(400).json({ error: 'Invalid guest token' });
  let moved = 0;
  for (const tbl of ['chat_threads', 'chat_messages', 'chat_blobs']) moved += db.prepare(`UPDATE ${tbl} SET user_id=? WHERE user_id=?`).run(req.user.id, aid).changes;
  res.json({ ok: true, moved });
});

// ---------- Settings and memory ----------
chatbotRouter.get('/prefs', aiAuth, (req, res) => res.json({ prefs: store.prefs(req.user.id), memory: req.user.anon ? [] : store.memories(req.user.id) }));
chatbotRouter.put('/prefs', aiAuth, (req, res) => res.json({ prefs: store.setPrefs(req.user.id, req.body || {}) }));
chatbotRouter.delete('/memory/:id', aiAuth, (req, res) => res.json({ ok: !!store.forget(req.user.id, req.params.id === 'all' ? '*' : req.params.id) }));
