// Live browsing for Cairn Chat, like Gemini's agent: open any site, look at what is on it right now, click links and
// buttons, use the site's own search box, go back, and report what it found. Each answer gets one browsing session.
//
// Three engines, best first:
//  1. A real headless Chromium (when CHROME_PATH / CAIRN_BROWSER_PATH points at one and playwright-core is installed):
//     runs the site's JavaScript, really clicks buttons and types into search boxes, and takes screenshots.
//  2. Plain HTTP (always available): reads the HTML, follows links and submits GET search forms.
//  3. A reader service (r.jina.ai) for JavaScript-only pages that come back empty over plain HTTP.
// Every address goes through the same public-internet checks as read_url (no localhost, private ranges, odd ports).
import dns from 'node:dns/promises';
import { safeGet, checkUrl, isPrivateIp, getText } from './net.js';
import { htmlToText, ent, hostOf } from './live.js';
import { putBlob } from './store.js';
import { askClient, clientCan } from './clientbridge.js';

const MAX_LINKS = 60;
const TEXT_MAX = 9000;

/** A preview image of a page (Gemini-style): our own screenshot when Chromium ran, otherwise a public thumbnail. */
export const shotUrl = (url) => `https://image.thum.io/get/width/900/crop/1100/noanimate/${url}`;

/** Links on a page: visible text + absolute http(s) URL, deduplicated, junk (empty, javascript:, anchors) removed. */
export function extractLinks(html, base) {
  const out = []; const seen = new Set();
  for (const m of String(html).matchAll(/<a\b([^>]*)>([\s\S]*?)<\/a>/gi)) {
    const href = (m[1].match(/\bhref\s*=\s*["']([^"']+)["']/i) || m[1].match(/\bhref\s*=\s*([^\s>]+)/i) || [])[1];
    if (!href || /^(#|javascript:|mailto:|tel:|data:)/i.test(href.trim())) continue;
    let url; try { url = new URL(ent(href), base); } catch { continue; }
    if (!/^https?:$/.test(url.protocol)) continue;
    url.hash = '';
    const label = (m[1].match(/\baria-label\s*=\s*["']([^"']+)["']/i) || [])[1];
    const text = ent(m[2]).slice(0, 90) || ent(label || '').slice(0, 90) || ent((m[1].match(/\btitle\s*=\s*["']([^"']+)["']/i) || [])[1] || '').slice(0, 90);
    if (!text || seen.has(url.href)) continue;
    seen.add(url.href);
    out.push({ text, url: url.href });
    if (out.length >= 200) break;
  }
  return out;
}

/** Links written as Markdown (what the reader service returns). */
function markdownLinks(md, base) {
  const out = []; const seen = new Set();
  for (const m of String(md).matchAll(/(?<!!)\[([^\]]{1,90})\]\((https?:\/\/[^\s)]+)\)/g)) {
    let u; try { u = new URL(m[2], base).href; } catch { continue; }
    if (seen.has(u)) continue; seen.add(u); out.push({ text: m[1].trim(), url: u });
  }
  return out;
}

/** The site's search box: the first GET form with a text/search input. */
export function extractSearchForm(html, base) {
  for (const m of String(html).matchAll(/<form\b([^>]*)>([\s\S]*?)<\/form>/gi)) {
    const attrs = m[1];
    const method = ((attrs.match(/\bmethod\s*=\s*["']?(\w+)/i) || [])[1] || 'get').toLowerCase();
    if (method !== 'get') continue;
    const inputs = [...m[2].matchAll(/<input\b([^>]*)>/gi)].map(x => x[1]);
    const box = inputs.find(a => /\btype\s*=\s*["']?(search|text)\b/i.test(a) || (!/\btype\s*=/i.test(a) && /\bname\s*=/i.test(a)));
    const name = box && (box.match(/\bname\s*=\s*["']?([^"'\s>]+)/i) || [])[1];
    if (!name) continue;
    const hidden = inputs.filter(a => /\btype\s*=\s*["']?hidden/i.test(a)).map(a => [(a.match(/\bname\s*=\s*["']?([^"'\s>]+)/i) || [])[1], ent((a.match(/\bvalue\s*=\s*["']([^"']*)["']/i) || [])[1] || '')]).filter(([n]) => n);
    let action; try { action = new URL(ent((attrs.match(/\baction\s*=\s*["']([^"']*)["']/i) || [])[1] || '') || base, base).href; } catch { continue; }
    return { action, name, hidden };
  }
  return null;
}

const norm = (s) => String(s || '').toLowerCase().replace(/\s+/g, ' ').trim();
/** Best link for "click X": exact text, then starts-with, then contains, then every word present; number = list index. */
export function pickLink(links, target) {
  const t = norm(target);
  if (!t) return null;
  const n = /^#?(\d{1,3})$/.exec(t);
  if (n) return links[+n[1] - 1] || null;
  if (/^https?:\/\//.test(t)) return links.find(l => norm(l.url) === t) || { text: target, url: String(target).trim() };
  const words = t.split(' ').filter(w => w.length > 1);
  const score = (l) => { const x = norm(l.text); if (x === t) return 4; if (x.startsWith(t)) return 3; if (x.includes(t)) return 2; if (words.length && words.every(w => x.includes(w) || norm(l.url).includes(w))) return 1; return 0; };
  let best = null, bs = 0;
  for (const l of links) { const s = score(l); if (s > bs) { best = l; bs = s; } }
  return best;
}

// ---------- Engine 1: real Chromium (optional) ----------
let pw = null, pwTried = false;
async function chromium() {
  const path = process.env.CAIRN_BROWSER_PATH || process.env.CHROME_PATH;
  if (!path || !(await import('node:fs')).existsSync(path)) return null;
  if (!pwTried) { pwTried = true; pw = await import('playwright-core').catch(() => null); }
  return pw ? { pw, path } : null;
}
async function hostIsPublic(host) {
  try { const list = await dns.lookup(host, { all: true }); return list.length > 0 && list.every(a => !isPrivateIp(a.address)); } catch { return false; }
}
async function openBrowser(session) {
  if (session.page) return session.page;
  const c = await chromium(); if (!c) return null;
  const browser = await c.pw.chromium.launch({ executablePath: c.path, headless: true, args: ['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'] });
  const context = await browser.newContext({ viewport: { width: 1280, height: 860 }, locale: 'en-IN', userAgent: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36' });
  // Same rules as plain HTTP: public http(s) hosts on standard ports only, for every request the page makes.
  const ok = new Map();
  await context.route('**/*', async (route) => {
    const u = route.request().url();
    if (/^(data|blob):/.test(u)) return route.continue();
    try { const url = checkUrl(u); const h = url.hostname.replace(/^\[|\]$/g, ''); if (!ok.has(h)) ok.set(h, await hostIsPublic(h)); return ok.get(h) ? route.continue() : route.abort('blockedbyclient'); }
    catch { return route.abort('blockedbyclient'); }
  });
  session.browser = browser; session.page = await context.newPage();
  session.page.setDefaultTimeout(12_000);
  return session.page;
}
async function snapshot(session, ctx) {
  const page = session.page;
  await page.waitForLoadState('networkidle', { timeout: 6000 }).catch(() => {});
  const html = await page.content();
  const url = page.url();
  let shot = '';
  try {
    const png = await page.screenshot({ type: 'jpeg', quality: 70 });
    shot = 'blob/' + putBlob(ctx.userId, ctx.threadId, 'image', 'image/jpeg', `Screenshot of ${hostOf(url)}`, png);
  } catch {}
  return { url, html, shot, engine: 'chromium' };
}

// ---------- Engines 2 + 3: HTTP and the reader ----------
async function httpLoad(url) {
  const r = await safeGet(url, { timeout: 10_000, maxBytes: 3_000_000, headers: { Accept: 'text/html,application/xhtml+xml;q=0.9,*/*;q=0.5' } });
  const ct = String(r.headers['content-type'] || '');
  if (r.status >= 400) throw Object.assign(new Error(`The site answered ${r.status}${r.status === 403 || r.status === 503 ? ' (it may block automated visitors)' : ''}`), { status: r.status, url: r.url });
  if (ct && !/html|text|xml/i.test(ct)) throw new Error(`This link is a ${ct.split(';')[0]} file, not a web page`);
  return { url: r.url, html: r.body.toString('utf8'), shot: shotUrl(r.url), engine: 'http' };
}
async function readerLoad(url) {
  const headers = { 'X-Return-Format': 'markdown' };
  if (process.env.JINA_API_KEY) headers.Authorization = `Bearer ${process.env.JINA_API_KEY}`;
  const md = await getText('https://r.jina.ai/' + url, 15_000, headers);
  const title = (md.match(/^Title:\s*(.+)$/m) || [])[1] || hostOf(url);
  const body = md.split(/^Markdown Content:\s*$/m)[1] || md;
  return { url, title, text: body.replace(/!\[[^\]]*\]\([^)]*\)/g, '').replace(/\n{3,}/g, '\n\n').trim(), links: markdownLinks(body, url), shot: shotUrl(url), engine: 'reader' };
}

/** Turns a loaded page into what the model sees and what the app shows. */
function digest(p) {
  const t = p.text != null ? { title: p.title, description: '', text: p.text } : htmlToText(p.html, TEXT_MAX + 2000);
  const links = p.links || extractLinks(p.html, p.url);
  const form = p.html ? extractSearchForm(p.html, p.url) : null;
  return { url: p.url, title: t.title || hostOf(p.url), description: t.description || '', text: String(t.text || '').slice(0, TEXT_MAX), links, form, shot: p.shot, engine: p.engine };
}

async function load(session, url, ctx) {
  const u = checkUrl(url).href;
  const page = await openBrowser(session).catch((e) => { console.warn('[chat] browser unavailable:', String(e.message).slice(0, 120)); return null; });
  if (page) {
    try { await page.goto(u, { waitUntil: 'domcontentloaded', timeout: 15_000 }); return digest(await snapshot(session, ctx)); }
    catch (e) { console.warn('[chat] chromium goto failed:', String(e.message).slice(0, 120)); }
  }
  let d = null, err = null;
  try { d = digest(await httpLoad(u)); } catch (e) { err = e; }
  // JavaScript-only page (almost no text) or blocked: try the reader, which renders pages in a real browser.
  if (!d || d.text.length < 400) {
    try { const r = digest(await readerLoad(d?.url || u)); if (r.text.length > (d?.text.length || 0)) d = r; } catch {}
  }
  if (!d) throw err || new Error('Could not open the page');
  return d;
}

/** Real clicks in Chromium: link or button by its visible text. Returns false when there is no such element. */
async function chromiumClick(session, target, ctx) {
  const page = session.page; if (!page) return null;
  // Exact names first ("new" must not hit "news"), then looser matches.
  const tries = [
    () => page.getByRole('link', { name: target, exact: true }).or(page.getByRole('button', { name: target, exact: true })),
    () => page.getByText(target, { exact: true }),
    () => page.getByRole('link', { name: target }).or(page.getByRole('button', { name: target })),
    () => page.getByText(target),
  ];
  let loc = null;
  for (const t of tries) { const l = t().first(); if (await l.isVisible().catch(() => false)) { loc = l; break; } }
  if (!loc) return null;
  await Promise.all([page.waitForLoadState('domcontentloaded', { timeout: 10_000 }).catch(() => {}), loc.click({ timeout: 8000 })]);
  await page.waitForTimeout(600);
  return digest(await snapshot(session, ctx));
}
async function chromiumSearch(session, query, ctx) {
  const page = session.page; if (!page) return null;
  const box = page.locator('input[type=search], input[name=q], input[name=query], input[name=search], input[name=k], input[name=s], [role=searchbox], input[type=text]').first();
  if (!(await box.count().catch(() => 0))) return null;
  await box.fill(String(query)); await box.press('Enter');
  await page.waitForLoadState('domcontentloaded', { timeout: 10_000 }).catch(() => {});
  await page.waitForTimeout(800);
  return digest(await snapshot(session, ctx));
}

async function onDevice(s, action, args, ctx) {
  const a = { action, url: '', target: String(args.target || '').slice(0, 200), query: String(args.query || args.target || '').slice(0, 200), session: ctx.threadId || '' };
  if (action === 'open' || !s.cur) {
    let url = String(args.url || '').trim(); if (!/^https?:\/\//i.test(url)) url = 'https://' + url.replace(/^\/+/, '');
    // Same rule as the server: public websites only, never the phone's local network.
    try { const u = checkUrl(url); if (!(await hostIsPublic(u.hostname.replace(/^\[|\]$/g, '')))) return null; a.url = u.href; a.action = 'open'; } catch { return null; }
  }
  const r = await askClient(ctx, 'browse', a, 25_000);
  if (!r || !/^https?:\/\//.test(String(r.url || ''))) return null;
  let shot = '';
  if (typeof r.shot === 'string' && r.shot.length > 1000 && r.shot.length < 1_400_000) {
    try { shot = 'blob/' + putBlob(ctx.userId, ctx.threadId, 'image', 'image/jpeg', `Screenshot of ${hostOf(r.url)}`, Buffer.from(r.shot, 'base64')); } catch {}
  }
  const links = (Array.isArray(r.links) ? r.links : []).filter(l => l && /^https?:\/\//.test(l.url) && l.text).slice(0, 200).map(l => ({ text: String(l.text).slice(0, 90), url: String(l.url).slice(0, 2000) }));
  return { url: String(r.url).slice(0, 2000), title: String(r.title || hostOf(r.url)).slice(0, 200), description: '', text: String(r.text || '').slice(0, TEXT_MAX), links, form: null, canSearch: !!r.canSearch, shot: shot || shotUrl(r.url), engine: 'cairn' };
}

/** One browsing step. args: { action: open|click|search|back, url, target, query }. */
export async function browse(args, ctx) {
  const s = (ctx.browse ||= { cur: null, history: [], steps: 0 });
  if (++s.steps > 12) throw new Error('Enough browsing for this answer. Answer from what you have seen.');
  const action = String(args.action || (args.url ? 'open' : args.query ? 'search' : 'click')).toLowerCase();
  let page;
  // On the user's phone through the Cairn browser (a real WebView, their network). Falls back to the server below.
  if (clientCan(ctx) && (s.device || action === 'open' || !s.cur)) {
    const dev = await onDevice(s, action, args, ctx);
    if (dev) { if (s.cur && s.cur.url !== dev.url) s.history.push(s.cur.url); s.cur = dev; s.device = true; return out(dev, action, args, s); }
    s.device = false;
  }
  if (action === 'open' || (!s.cur && args.url)) {
    let url = String(args.url || '').trim();
    if (!/^https?:\/\//i.test(url)) url = 'https://' + url.replace(/^\/+/, '');
    page = await load(s, url, ctx);
  } else if (!s.cur) {
    throw new Error('Open a page first (action "open" with a url).');
  } else if (action === 'back') {
    const prev = s.history.pop(); if (!prev) throw new Error('Nothing to go back to.');
    page = await load(s, prev, ctx); s.cur = page; return out(page, action, args, s);
  } else if (action === 'search') {
    const q = String(args.query || args.target || '').trim(); if (!q) throw new Error('What should I search for on the site?');
    page = await chromiumSearch(s, q, ctx).catch(() => null);
    if (!page) {
      const f = s.cur.form;
      if (f) { const u = new URL(f.action); for (const [n, v] of f.hidden) u.searchParams.set(n, v); u.searchParams.set(f.name, q); page = await load(s, u.href, ctx); }
      else throw new Error(`This page has no search box I can use. Try clicking a link instead, or web_search for "${q} ${hostOf(s.cur.url)}".`);
    }
  } else {
    const target = String(args.target || args.url || '').trim(); if (!target) throw new Error('Which link or button should I click?');
    // A list number or a URL is unambiguous: follow it directly. Otherwise click it like a person would.
    page = /^#?\d{1,3}$|^https?:\/\//.test(target) ? null : await chromiumClick(s, target, ctx).catch(() => null);
    if (!page) {
      const link = pickLink(s.cur.links, target);
      if (!link) throw new Error(`No link or button like "${target}" on this page. Some links here: ${s.cur.links.slice(0, 15).map(l => l.text).join(' · ')}`);
      page = await load(s, link.url, ctx);
    }
  }
  if (s.cur && s.cur.url !== page.url) s.history.push(s.cur.url);
  s.cur = page;
  return out(page, action, args, s);
}

function out(page, action, args) {
  return {
    page,
    model: {
      url: page.url, title: page.title, ...(page.description ? { description: page.description } : {}),
      text: page.text,
      links: page.links.slice(0, MAX_LINKS).map((l, i) => `${i + 1}. ${l.text} → ${l.url}`),
      can_search: !!page.form || page.engine === 'chromium' || !!page.canSearch,
      ...(page.engine === 'cairn' ? { via: "the user's Cairn browser" } : {}),
      note: 'This is the live page right now. To go deeper call browse again: action "click" with target = a link text or its number, action "search" with query, or action "back". Cite this page as [n].',
    },
    view: { url: page.url, title: page.title, shot: page.shot, action, target: String(args.target || args.query || '').slice(0, 80), engine: page.engine },
  };
}

/** Closes the Chromium session (if one was opened) at the end of an answer. */
export async function closeBrowse(ctx) {
  const b = ctx?.browse?.browser; if (b) { ctx.browse.browser = null; ctx.browse.page = null; await b.close().catch(() => {}); }
}
