// 3.8.0: Cairn Chat API (threads, ownership, browser hand-off links, guest claim, uploads, files, sandbox headers).
// Run against a dev server with CAPTCHA_DEV_ANSWER=1. Does not call the AI (no keys needed).
import assert from 'node:assert/strict';
const B = process.env.BASE || 'http://localhost:8787';
const j = async (p, o = {}) => { const r = await fetch(B + p, { ...o, headers: { 'Content-Type': 'application/json', ...(o.headers || {}) }, body: o.body ? JSON.stringify(o.body) : undefined }); return { s: r.status, d: await r.json().catch(() => ({})), h: r.headers }; };
const signup = async (tag) => {
  const cap = (await j('/api/auth/captcha')).d;
  const su = await j('/api/auth/signup', { method: 'POST', body: { email: `${tag}${Date.now()}@example.com`, password: 'Secure-Passw0rd-123', name: 'Chat Tester', captchaToken: cap.token, captchaAnswer: cap.devAnswer } });
  assert.equal(su.s, 200, JSON.stringify(su.d));
  return { Authorization: 'Bearer ' + su.d.accessToken };
};

const st = await j('/api/chatbot/status');
assert.equal(st.s, 200); assert.equal(st.d.ok, true);
assert.equal((await j('/api/chatbot/threads')).s, 401, 'threads need a session or guest token');

// Guest: create a chat, it stays private to that guest.
const g = (await j('/api/ai/device', { method: 'POST', body: { platform: 'test' } })).d.token;
const G = { Authorization: 'Bearer ' + g };
const t = await j('/api/chatbot/threads', { method: 'POST', headers: G });
assert.equal(t.s, 200); const tid = t.d.thread.id;
assert.equal((await j('/api/chatbot/threads', { headers: G })).d.threads.length, 1);

const A = await signup('chat');
const other = await signup('chat2');
assert.equal((await j(`/api/chatbot/threads/${tid}`, { headers: other })).s, 404, "someone else's chat is not visible");
assert.equal((await j(`/api/chatbot/threads/${tid}/messages`, { method: 'POST', headers: other, body: { text: 'hi' } })).s, 404);
assert.equal((await j(`/api/chatbot/threads/${tid}`, { method: 'PATCH', headers: G, body: { title: 'Renamed', pinned: true } })).s, 200);
const got = await j(`/api/chatbot/threads/${tid}`, { headers: G });
assert.equal(got.d.thread.title, 'Renamed'); assert.equal(got.d.thread.pinned, true);

// Empty messages are rejected before any AI call.
assert.equal((await j(`/api/chatbot/threads/${tid}/messages`, { method: 'POST', headers: G, body: { text: '   ' } })).s, 400);

// Guest chats move into the account on sign-in; a wrong secret does nothing.
assert.equal((await j('/api/chatbot/claim', { method: 'POST', headers: A, body: { guest: g.split('.')[0] + '.wrong' } })).s, 400);
const cl = await j('/api/chatbot/claim', { method: 'POST', headers: A, body: { guest: g } });
assert.equal(cl.s, 200); assert.ok(cl.d.moved >= 1);
assert.equal((await j('/api/chatbot/threads', { headers: A })).d.threads.length, 1);
assert.equal((await j('/api/chatbot/threads', { headers: G })).d.threads.length, 0);

// Browser hand-off: page context + one-time sign-in link (code only in the fragment, single use).
const ctx = await j('/api/chatbot/context', { method: 'POST', headers: A, body: { url: 'https://example.com/a', title: 'Example', text: 'Hello page' } });
assert.equal(ctx.s, 200); assert.match(ctx.d.id, /^ctx_/);
assert.equal((await j('/api/chatbot/context', { method: 'POST', headers: A, body: { url: 'file:///etc/passwd' } })).s, 400);
assert.equal((await j('/api/chatbot/context/' + ctx.d.id, { headers: other })).s, 404, 'page context is private');
assert.equal((await j('/api/chatbot/context/' + ctx.d.id, { headers: A })).d.title, 'Example');
assert.equal((await j('/api/chatbot/link', { method: 'POST', body: {} })).s, 401);
const link = await j('/api/chatbot/link', { method: 'POST', headers: A, body: { contextId: ctx.d.id, from: 'desktop', prompt: 'Summarise this page' } });
assert.equal(link.s, 200);
const u = new URL(link.d.url);
assert.equal(u.pathname, '/chat/'); assert.equal(u.searchParams.get('ctx'), ctx.d.id); assert.ok(!u.search.includes('code='));
const code = new URLSearchParams(u.hash.slice(1)).get('code');
const red = await j('/api/chatbot/link/redeem', { method: 'POST', body: { code } });
assert.equal(red.s, 200); assert.ok(red.d.accessToken && red.d.user?.email);
assert.equal((await j('/api/chatbot/link/redeem', { method: 'POST', body: { code } })).s, 400, 'links work once');

// Prefs and memory.
const pr = await j('/api/chatbot/prefs', { method: 'PUT', headers: A, body: { language: 'hinglish', style: 'concise', about: 'Lives in Kota', bogus: 'x' } });
assert.equal(pr.d.prefs.language, 'hinglish'); assert.equal(pr.d.prefs.bogus, undefined);
assert.equal((await j('/api/chatbot/prefs', { method: 'PUT', headers: A, body: { language: 'klingon' } })).d.prefs.language, 'auto');

// Uploads: text files are read, any other file is accepted and described, images stored behind an unguessable id.
const up = async (name, type, data, H = A) => { const fd = new FormData(); fd.append('file', new Blob([data], { type }), name); const r = await fetch(B + '/api/chatbot/upload', { method: 'POST', headers: H, body: fd }); return { s: r.status, d: await r.json() }; };
const tx = await up('notes.md', 'text/markdown', '# Notes\nhello');
assert.equal(tx.s, 200); assert.equal(tx.d.kind, 'text'); assert.match(tx.d.text, /hello/);
const bin = await up('a.exe', 'application/octet-stream', 'MZ');
assert.equal(bin.s, 200); assert.equal(bin.d.kind, 'text'); assert.ok(bin.d.note || bin.d.text);
const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64');
const im = await up('dot.png', 'image/png', png);
assert.equal(im.s, 200); assert.match(im.d.id, /^b_/);
const blob = await fetch(`${B}/api/chatbot/blob/${im.d.id}`);
assert.equal(blob.status, 200); assert.equal(blob.headers.get('content-type'), 'image/png');
assert.match(blob.headers.get('content-security-policy'), /default-src 'none'/);
assert.equal((await fetch(`${B}/api/chatbot/blob/b_${'x'.repeat(22)}`)).status, 404);
assert.equal((await fetch(`${B}/api/chatbot/file/m_${'x'.repeat(22)}/f_x`)).status, 404);

// Web app and artifact sandbox headers.
const page = await fetch(B + '/chat/');
assert.equal(page.status, 200);
assert.match(page.headers.get('permissions-policy'), /microphone=\(self\)/);
assert.match(page.headers.get('content-security-policy'), /script-src 'self'/);
assert.match(page.headers.get('content-security-policy'), /frame-ancestors 'none'/);
const sb = await fetch(B + '/chat/sandbox.html');
assert.equal(sb.status, 200);
assert.match(sb.headers.get('content-security-policy'), /frame-ancestors 'self'/);
assert.doesNotMatch(sb.headers.get('content-security-policy'), /connect-src 'self'|default-src 'self'/, 'the sandbox must not reach Cairn APIs as same-origin');
assert.equal(sb.headers.get('x-frame-options'), 'SAMEORIGIN');
assert.match(sb.headers.get('content-security-policy'), /sandbox allow-scripts/); assert.doesNotMatch(sb.headers.get('content-security-policy'), /allow-same-origin/);

// Delete everything.
assert.equal((await j('/api/chatbot/threads', { method: 'DELETE', headers: A })).s, 200);
assert.equal((await j('/api/chatbot/threads', { headers: A })).d.threads.length, 0);
console.log('Cairn Chat smoke test passed');
