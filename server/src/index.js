import express from 'express';
import http from 'node:http';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import helmet from 'helmet';
import { strictCors, securityHeaders } from './security.js';
import rateLimit from 'express-rate-limit';
import { config } from './config.js';
import { db, now } from './db.js';
import { supabaseEnabled } from './supabase.js';
import { authRouter, requireAuth } from './auth.js';
import { passkeyRouter } from './passkey.js';
import { devicesRouter } from './devices.js';
import { approvalsRouter } from './approvals.js';
import { transfersRouter } from './transfers.js';
import { aiRouter } from './ai.js';
import { attachHub } from './hub.js';
import { syncRouter } from './sync.js';
import { oidcRouter, oauthApi } from './oidc.js';
import { safetyRouter, startSafety } from './safety.js';
import { statsRouter } from './stats.js';
import { ingestRouter } from './analytics.js';
import { chatbotRouter } from './chatbot/index.js';
import { readFileSync } from 'node:fs';
import { sendMail } from './mail.js';

const VERSION = (() => { try { return JSON.parse(readFileSync(new URL('../package.json', import.meta.url))).version; } catch { return '0.0.0'; } })();
const app = express();
app.set('trust proxy', 1);
app.disable('x-powered-by');
app.use(helmet({ contentSecurityPolicy: {
  directives: { defaultSrc: ["'self'"], imgSrc: ["'self'", 'data:', 'https:'], styleSrc: ["'self'", "'unsafe-inline'", 'https://api.fontshare.com'],
    fontSrc: ["'self'", 'https://cdn.fontshare.com'], scriptSrc: ["'self'"], connectSrc: ["'self'", 'https://api.github.com'], frameAncestors: ["'none'"] } },
  frameguard: { action: 'deny' }, crossOriginEmbedderPolicy: { policy: 'credentialless' }, crossOriginOpenerPolicy: { policy: 'same-origin' } }));
app.use(securityHeaders);
// Bearer-token API (no cookies): strict origin allowlist, public OIDC endpoints get '*' without credentials.
app.use(strictCors);
// 4 MB for every JSON body except sync uploads, which parse their own larger bodies (20 MB batch, 10 MB per kind).
// A global parser here used to run first and reject anything over 4 MB, so big syncs failed with 413.
const json4mb = express.json({ limit: '4mb' });
const bigSync = (req) => (req.method === 'POST' && req.path === '/api/sync/v2/changes') || (req.method === 'PUT' && /^\/api\/sync\/(?!v2\/)[^/]+$/.test(req.path));
app.use((req, res, next) => (bigSync(req) ? next() : json4mb(req, res, next)));
// Safety lookups and analytics pings have their own (higher) limits: many phones share one carrier IP.
app.use('/api', rateLimit({ windowMs: 60_000, limit: 600, standardHeaders: true, legacyHeaders: false, skip: (req) => /^\/(t|safety)(\/|$)/.test(req.path) }));

app.get('/api/health', (_req, res) => res.set('Cache-Control', 'no-store').json({ ok: true, time: now(), uptime: Math.round(process.uptime()), version: VERSION, storage: config.tursoUrl ? 'turso' : supabaseEnabled() ? 'supabase' : 'local' }));
app.use('/api/auth', authRouter);
app.use('/api/passkeys', passkeyRouter);
app.use('/api/devices', devicesRouter);
app.use('/api/approvals', approvalsRouter);
app.use('/api/transfers', transfersRouter);
app.use('/api/ai', aiRouter);
// Aliases so any OpenAI-style client path reaches the same AI proxy instead of a 404.
app.use(['/api/v1/ai', '/api/chat', '/v1', '/api/v1'], (req, _res, next) => { if (req.method === 'POST' && /^\/(chat(\/completions)?|completions)?\/?$/.test(req.path)) req.url = '/chat'; next(); }, aiRouter);
app.use('/api/chatbot', chatbotRouter);
app.use('/api/sync/v2', syncRouter);
app.use('/api/oauth', oauthApi);
app.use('/api/safety', safetyRouter);
app.use('/api/admin', statsRouter);
app.use('/api/t', express.text({ type: 'text/plain', limit: '64kb' }), (req, _res, next) => { if (typeof req.body === 'string') { try { req.body = JSON.parse(req.body); } catch { req.body = {}; } } next(); }, ingestRouter);
startSafety();
app.use('/', oidcRouter);

// Public website: contact form + Pro waitlist (rate-limited, validated, stored for the team)
const contactLimiter = rateLimit({ windowMs: 60 * 60_000, limit: 10, standardHeaders: true, legacyHeaders: false });
app.post('/api/public/contact', contactLimiter, (req, res) => {
  const b = req.body || {};
  const kind = b.kind === 'waitlist' ? 'waitlist' : 'contact';
  const email = String(b.email || '').trim().slice(0, 200);
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) return res.status(400).json({ error: 'Please enter a valid email address' });
  if (b.website) return res.json({ ok: true }); // honeypot
  const body = String(b.message || '').slice(0, 5000);
  if (kind === 'contact' && body.trim().length < 5) return res.status(400).json({ error: 'Please write a short message' });
  db.prepare('INSERT INTO messages (kind, name, email, topic, body, ip, created_at) VALUES (?,?,?,?,?,?,?)')
    .run(kind, String(b.name || '').slice(0, 120), email, String(b.topic || '').slice(0, 60), body, req.ip, now());
  res.json({ ok: true });
});

// Cairn Pro UPI payments: the app reports each payment (UPI status reply or the UTR the user typed) so the team can
// match it against the UPI statement. Stored with the contact messages and emailed to support.
const payLimiter = rateLimit({ windowMs: 60 * 60_000, limit: 20, standardHeaders: true, legacyHeaders: false });
const PLANS = { monthly: 199, halfyear: 999, annual: 1799 };
app.post('/api/public/payment', payLimiter, (req, res) => {
  const b = req.body || {};
  const plan = String(b.plan || '');
  if (!PLANS[plan]) return res.status(400).json({ error: 'Unknown plan' });
  const ref = String(b.ref || '').replace(/[^A-Za-z0-9:]/g, '').slice(0, 40);
  if (ref.length < 6) return res.status(400).json({ error: 'Missing payment reference' });
  const email = String(b.email || '').trim().slice(0, 200);
  const rec = { plan, amount: PLANS[plan], ref, until: Number(b.until) || 0, device: String(b.device || '').slice(0, 80), app: String(b.app || '').slice(0, 20) };
  db.prepare('INSERT INTO messages (kind, name, email, topic, body, ip, created_at) VALUES (?,?,?,?,?,?,?)')
    .run('payment', rec.device, email, plan, JSON.stringify(rec), req.ip, now());
  sendMail(config.supportEmail || 'jangid.pranshu1989@gmail.com', `Cairn Pro payment: ${plan} ₹${rec.amount} (${ref})`,
    `Plan: ${plan}\nAmount: ₹${rec.amount}\nReference: ${ref}\nUser email: ${email || '-'}\nDevice: ${rec.device || '-'}\nApp: ${rec.app}\nValid until: ${rec.until ? new Date(rec.until).toISOString() : '-'}\n\nMatch this reference in your UPI app (8529418454@fam).`).catch(() => {});
  res.json({ ok: true });
});

// Encrypted sync blobs (client encrypts before upload; server never sees plaintext passwords)
const SYNC_KINDS = new Set(['bookmarks', 'settings', 'passwords', 'history']);
app.get('/api/sync/:kind', requireAuth, (req, res) => {
  if (!SYNC_KINDS.has(req.params.kind)) return res.status(400).json({ error: 'bad kind' });
  const row = db.prepare('SELECT data, updated_at FROM sync_blobs WHERE user_id=? AND kind=?').get(req.user.id, req.params.kind);
  res.json(row || { data: null, updated_at: 0 });
});
app.put('/api/sync/:kind', requireAuth, express.json({ limit: '10mb' }), (req, res) => {
  if (!SYNC_KINDS.has(req.params.kind)) return res.status(400).json({ error: 'bad kind' });
  const data = String(req.body?.data || '');
  db.prepare('INSERT INTO sync_blobs (user_id, kind, data, updated_at) VALUES (?,?,?,?) ON CONFLICT(user_id, kind) DO UPDATE SET data=excluded.data, updated_at=excluded.updated_at')
    .run(req.user.id, req.params.kind, data, now());
  res.json({ ok: true, updated_at: now() });
});

// Hosted account pages (sign-in, passkeys, reset) live in /public
const __dirname = path.dirname(fileURLToPath(import.meta.url));
// Legacy /account.html (used by older desktop builds for ?handoff=desktop) -> new Accounts portal. Relative redirects keep proxy prefixes.
let _404;
const page404 = () => (_404 ??= readFileSync(path.join(__dirname, '..', 'web', '404.html'), 'utf8')).replaceAll('{{BASE}}', config.publicUrl);
const qs = (req) => { const i = req.originalUrl.indexOf('?'); return i < 0 ? '' : req.originalUrl.slice(i); };
app.get(['/account', '/account.html'], (req, res) => res.redirect(302, 'accounts/' + qs(req)));
app.get('/', (req, res) => res.redirect(302, (req.cairnPrefixed ? config.publicUrl + '/' : '') + 'accounts/' + qs(req)));
// The SDK is embedded by third-party sites, so it must be loadable cross-origin (helmet defaults CORP to same-origin).
app.use('/sdk', (_req, res, next) => { res.set('Cross-Origin-Resource-Policy', 'cross-origin'); next(); });
// Cairn Chat: the app may use the microphone (voice input). Artifacts run in /chat/sandbox, a separate
// opaque-origin frame (sandbox without allow-same-origin) that is allowed to load scripts from a few CDNs.
const SANDBOX_CSP = "default-src 'none'; script-src 'unsafe-inline' 'unsafe-eval' blob: https://cdn.jsdelivr.net https://unpkg.com https://cdnjs.cloudflare.com https://cdn.tailwindcss.com https://esm.sh; " +
  "style-src 'unsafe-inline' https:; img-src https: data: blob:; font-src https: data:; media-src https: data: blob:; connect-src https:; frame-ancestors 'self'; form-action 'none'; base-uri 'none'; " +
  // Opaque origin even if someone opens it directly: it can never read Cairn's localStorage tokens.
  'sandbox allow-scripts allow-popups allow-popups-to-escape-sandbox allow-forms allow-modals allow-downloads allow-pointer-lock';
app.use('/chat', (req, res, next) => {
  res.set('Permissions-Policy', 'camera=(), microphone=(self), geolocation=(), payment=()');
  if (/^\/sandbox(\.html)?$/.test(req.path)) { res.set({ 'Content-Security-Policy': SANDBOX_CSP, 'X-Frame-Options': 'SAMEORIGIN', 'Cache-Control': 'no-cache' }); res.removeHeader('Cross-Origin-Opener-Policy'); }
  else res.set('Content-Security-Policy', res.get('Content-Security-Policy').replace("img-src 'self' data: https:", "img-src 'self' data: blob: https:").replace("connect-src 'self'", "connect-src 'self' https://image.pollinations.ai"));
  next();
});
app.use(express.static(path.join(__dirname, '..', 'web'), { extensions: ['html'] }));
app.use((req, res) => {
  if (req.method === 'GET' && !req.path.startsWith('/api/') && req.accepts(['html', 'json']) === 'html')
    return res.status(404).type('html').send(page404());
  res.status(404).json({ error: 'Not found' });
});

let _err;
const pageError = (code, title, msg) => (_err ??= readFileSync(path.join(__dirname, '..', 'web', 'error.html'), 'utf8'))
  .replaceAll('{{BASE}}', config.publicUrl).replaceAll('{{CODE}}', String(code)).replaceAll('{{TITLE}}', title).replaceAll('{{MSG}}', msg);
app.use((err, req, res, _next) => {
  const status = err.status || err.statusCode || 500;
  if (status >= 500) console.error(err);
  const msg = err.code === 'LIMIT_FILE_SIZE' ? 'File too large' : err.type === 'entity.parse.failed' ? 'Invalid JSON' : err.type === 'entity.too.large' ? 'Request too large' : status >= 500 ? 'Internal error' : 'Bad request';
  if (res.headersSent) return;
  if (req.method === 'GET' && !req.path.startsWith('/api/') && req.accepts(['html', 'json']) === 'html')
    return res.status(status).type('html').send(pageError(status, status >= 500 ? 'Something went wrong on our side' : 'That request didn\u2019t work', status >= 500 ? 'Cairn hit an unexpected error. Please try again in a moment.' : 'The link or request looks incomplete. Go back and try again.'));
  res.status(status).json({ error: msg });
});

// Last line of defence: log and keep serving instead of exiting on one bad request (Render would restart us and drop
// every WebSocket and pending approval).
process.on('uncaughtException', (e) => console.error('[fatal] uncaught', e));
process.on('unhandledRejection', (e) => console.error('[fatal] unhandled rejection', e));

// Hosts that forward a backend under a path prefix (e.g. pplx.app's /port/8787/...) may or may not strip it: drop it here
// so routes, static files and the /ws upgrade match either way. PUBLIC_URL carries the prefix for absolute links.
const PREFIX = /^\/port\/\d+(?=\/|\?|$)/;
const unprefix = (req) => { if (PREFIX.test(req.url)) { const u = req.url.replace(PREFIX, ''); req.cairnPrefixed = true; req.url = u.startsWith('/') ? u : '/' + u; } };
const server = http.createServer((req, res) => { unprefix(req); app(req, res); });
server.prependListener('upgrade', (req) => unprefix(req));
attachHub(server);
server.listen(config.port, () => console.log(`Cairn server on :${config.port} · issuer ${config.publicUrl} · AI providers: groq=${!!config.groqKey} nvidia=${!!config.nvidiaKey}`));
