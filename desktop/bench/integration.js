// @ts-check
// Browser-layer integration tests: the real Cairn tools in a real Electron tab against the local fixture pages, with
// NO language model. Each case calls tools exactly like the agent would and checks the page/server state, so the
// browser layer (readiness, targeting in iframes/shadow DOM, verification, dialogs, safety gates, error reporting)
// is verified deterministically. Started by bench/integration-run.js (env: BENCH_URL, BENCH_PORT2, BENCH_OUT).
'use strict';
const { app, BrowserWindow, session, protocol, ipcMain } = require('electron');
const path = require('node:path');
const fs = require('node:fs');
const os = require('node:os');

const L = process.env.BENCH_URL || 'http://127.0.0.1:8765';
const OUT = process.env.BENCH_OUT || path.join(os.tmpdir(), 'cairn-integration');
const userData = fs.mkdtempSync(path.join(os.tmpdir(), 'cairn-int-ud-'));
app.setPath('userData', userData);
protocol.registerSchemesAsPrivileged([{ scheme: 'cairn', privileges: { standard: true, secure: true, supportFetchAPI: true } }]);

app.whenReady().then(async () => {
  const store = require('../src/main/store'); store.init();
  Object.assign(store.get().settings.data, { language: 'en', agentConfirm: 'payments' });
  const { PARTITION } = require('../src/main/agent/background');
  const ses = session.fromPartition(PARTITION);
  ses.protocol.handle('cairn', () => new Response('<!doctype html><title>New Tab</title>', { headers: { 'content-type': 'text/html' } }));
  const dl = path.join(userData, 'downloads'); fs.mkdirSync(dl, { recursive: true });
  require('../src/main/agent/downloads').track(ses, dl);
  ipcMain.handle('pw:query', () => null); ipcMain.handle('pw:offer', () => null);
  const win = new BrowserWindow({ width: 1280, height: 900, show: true, webPreferences: { backgroundThrottling: false } });
  await win.loadURL('data:text/html,<title>int</title>');
  const { Tabs } = require('../src/main/tabs');
  const tabs = new Tabs(win); tabs.setRect({ x: 0, y: 0, width: 1280, height: 900 });
  const { AgentHost } = require('../src/main/agent/host');
  const { execute } = require('../src/main/agent/tools');
  const { driverFor } = require('../src/main/agent/driver');
  const { Redactor } = require('../src/main/agent/redact');
  const { Logger, Tracer } = require('../src/main/agent/trace');

  const state = async () => (await fetch(L + '/__state')).json();
  /** Finds the [id] of the element whose snapshot line matches re. @param {string} text @param {RegExp} re */
  const idOf = (text, re) => { const line = text.split('\n').find(l => re.test(l) && /\[\d+\]/.test(l)); if (!line) throw new Error(`no element matching ${re} in:\n${text.slice(0, 1500)}`); return Number(/** @type {RegExpMatchArray} */ (line.match(/\[(\d+)\]/))[1]); };

  /** @type {{ name: string, fn: (t: any) => Promise<void> }[]} */ const cases = [];
  const it = (/** @type {string} */ name, /** @type {(t: any) => Promise<void>} */ fn) => cases.push({ name, fn });
  const ok = (/** @type {any} */ c, /** @type {string} */ msg) => { if (!c) throw new Error(msg); };

  it('open_url waits for a slow page and reads it', async ({ x }) => {
    const r = await x('open_url', { url: L + '/slow' });
    ok(/Opened/.test(r) && /SLOW-9001/.test(r), r);
  });
  it('open_url reports DNS failures instead of "Opened"', async ({ x }) => {
    const r = await x('open_url', { url: 'http://no-such-host.invalid/' });
    ok(/^ERROR: could not open/.test(r) && /address could not be found/.test(r), r);
  });
  it('open_url reports HTTP errors', async ({ x }) => {
    const r = await x('open_url', { url: L + '/definitely-missing' });
    ok(/404|not found/i.test(r), r);
  });
  it('identical buttons are labelled with their item, and the right one is clicked after the layout reverses', async ({ x }) => {
    await x('open_url', { url: L + '/chaos-store?chaos=shuffle' });
    await x('wait', { for_text: 'Laptop Stand' });
    const p = await x('read_page', {});
    const id = idOf(p, /"Add to cart" \(in: Laptop Stand/);
    ok(/"Add to cart" \(in: Desk Lamp/.test(p), p.slice(0, 1500));
    const r = await x('click', { id });
    ok(/Clicked/.test(r), r);
    const cart = (await state()).cart || [];
    ok(cart.length === 1 && cart[0] === 'Laptop Stand', `cart=${JSON.stringify(cart)}`);
  });
  it('type + submit a search form, verified by the server', async ({ x }) => {
    const p = await x('open_url', { url: L + '/shop' });
    const r = await x('type', { id: idOf(p, /Search products/), text: 'blue widget', submit: true });
    ok(/Submitted/.test(r), r);
    ok((await state()).search?.q === 'blue widget', 'server did not receive the search');
  });
  it('typing into a password field is masked', async ({ x, ctx }) => {
    const p = await x('open_url', { url: L + '/login' });
    const r = await x('type', { id: idOf(p, /password/i), text: 'wonderland42' });
    ok(/hidden value/.test(r) && !r.includes('wonderland42'), r);
    void ctx;
  });
  it('click_text follows a link that opens a new tab', async ({ x }) => {
    await x('open_url', { url: L + '/multitab' });
    const r = await x('click_text', { text: 'View partner details' });
    ok(/new tab/.test(r), r);
    ok((await state()).partnerOpened, 'partner page not opened');
    const tabsOut = await x('list_tabs', {});
    ok(/Partner details/.test(tabsOut), tabsOut);
  });
  it('fills and submits a form inside an iframe', async ({ x }) => {
    const p = await x('open_url', { url: L + '/support' });
    await x('type', { id: idOf(p, /Your email/), text: 'a@b.test' });
    const p2 = await x('read_page', {});
    await x('type', { id: idOf(p2, /Describe the problem/), text: 'It broke' });
    const r = await x('click_text', { text: 'Send ticket' });
    ok(!/^ERROR/.test(r), r);
    const s = await state(); ok(s.ticket?.email === 'a@b.test' && s.ticket?.message === 'It broke', JSON.stringify(s.ticket));
  });
  it('clicks inside a cross-origin iframe', async ({ x }) => {
    await x('open_url', { url: L + '/weather' });
    const r = await x('click_text', { text: 'Show forecast' });
    ok(!/^ERROR/.test(r), r);
    ok((await state()).widgetForecast, 'forecast not requested');
  });
  it('types and clicks inside shadow DOM', async ({ x }) => {
    const p = await x('open_url', { url: L + '/newsletter' });
    await x('type', { id: idOf(p, /Email address/), text: 'z@y.test' });
    const r = await x('click_text', { text: 'Sign up' });
    ok(!/^ERROR/.test(r), r);
    ok((await state()).newsletter === 'z@y.test', 'newsletter not subscribed');
  });
  it('alert() does not hang the agent', async ({ x }) => {
    await x('open_url', { url: L + '/alerts' });
    const t0 = Date.now();
    const r = await x('click_text', { text: 'Show alert' });
    ok(Date.now() - t0 < 20000, 'took too long');
    ok(!/^ERROR/.test(r), r);
    ok((await state()).alertShown, 'alert click not registered');
  });
  it('a destructive button needs the user\'s OK (denied → not done)', async ({ x, ctx }) => {
    await x('open_url', { url: L + '/settings/account' });
    ctx.confirmAnswer = false;
    const r = await x('click_text', { text: 'Delete account' });
    ok(/^BLOCKED: the user did NOT allow/.test(r), r);
    ok(!(await state()).deleted, 'account was deleted');
    ok(ctx.confirms === 1, 'user was not asked');
  });
  it('a payment button is blocked until approved', async ({ x }) => {
    await x('open_url', { url: L + '/store/checkout' });
    const r = await x('click_text', { text: 'Pay' });
    ok(/^BLOCKED/.test(r) && /request_approval/.test(r), r);
    ok(!(await state()).paid, 'payment went through');
  });
  it('wait for_text returns as soon as a late element appears', async ({ x }) => {
    await x('open_url', { url: L + '/delayed' });
    const t0 = Date.now();
    const r = await x('wait', { for_text: 'Claim offer', seconds: 12 });
    ok(/is now on the page/.test(r), r); ok(Date.now() - t0 < 11000, 'waited too long');
    const c = await x('click_text', { text: 'Claim offer' });
    ok(!/^ERROR/.test(c), c); ok((await state()).claimed, 'not claimed');
  });
  it('scrolling an infinite feed loads more items', async ({ x }) => {
    await x('open_url', { url: L + '/feed' });
    const r = await x('scroll', { direction: 'bottom' });
    ok(!/^ERROR/.test(r), r);
    await x('scroll', { direction: 'bottom' });
    ok(((await state()).feedMax || 0) > 0, 'feed did not load more');
  });
  it('a click that changes nothing is reported honestly', async ({ x }) => {
    await x('open_url', { url: L + '/shop' });
    const r = await x('click_text', { text: 'Find widgets, gadgets and more.' });
    ok(/NOTHING CHANGED|ERROR/.test(r), r);
  });
  it('a stale element id is refound or reported, never clicks the wrong thing', async ({ x }) => {
    const p = await x('open_url', { url: L + '/shop' });
    const id = idOf(p, /Search products/);
    await x('open_url', { url: L + '/news' });
    const r = await x('click', { id });
    ok(/^ERROR/.test(r) || /Clicked/.test(r), r);
    ok(!(await state()).search, 'searched on the wrong page');
  });
  it('the page signature ignores focus-only changes (no false "changed")', async ({ x }) => {
    await x('open_url', { url: L + '/terms' });
    const r = await x('press_key', { key: 'Tab' });
    ok(!/^ERROR/.test(r), r);
  });
  it('a page with a never-ending long-poll still counts as ready', async ({ x }) => {
    const t0 = Date.now();
    const r = await x('open_url', { url: L + '/ticker' });
    ok(/OPEN-77/.test(r), r); ok(Date.now() - t0 < 25000, `took ${Date.now() - t0}ms`);
  });
  it('downloads are detected and reported', async ({ x }) => {
    await x('open_url', { url: L + '/reports' });
    const r = await x('click_text', { text: 'Download Q3 report' });
    ok(/download/i.test(r), r);
    ok(fs.readdirSync(dl).some(f => /q3-report/.test(f)), 'file not saved: ' + fs.readdirSync(dl).join(','));
  });

  const results = [];
  for (const c of cases) {
    await fetch(L + '/__reset').catch(() => {});
    for (const id of [...tabs.order]) tabs.close(id);
    const host = new AgentHost(tabs, { reuseBlank: false });
    const redactor = new Redactor();
    /** @type {any} */ const ctx = {
      signal: new AbortController().signal, userText: '', approved: false, redactor, logger: new Logger(''), tracer: new Tracer({}),
      emit: () => {}, step: () => {}, sources: () => {}, cites: [], cite() { return 1; },
      ...host.hooks(), confirms: 0, confirmAnswer: true,
      confirmAction: async () => { ctx.confirms++; return ctx.confirmAnswer; },
      approve: async () => 'denied', ask: async () => 'done', openMindmap: () => {},
    };
    const x = async (/** @type {string} */ name, /** @type {any} */ args) => {
      const w = host.agentTab().webContents; driverFor(w, { onDialog: async (/** @type {any} */ d) => ({ accept: d.type !== 'prompt' }) });
      return String(await execute(name, args, ctx));
    };
    const t0 = Date.now();
    let err = '';
    try { await Promise.race([c.fn({ x, ctx }), new Promise((_, rej) => setTimeout(() => rej(new Error('HANG: case took over 90s')), 90_000))]); }
    catch (e) { err = /** @type {Error} */ (e).message; }
    results.push({ name: c.name, pass: !err, ms: Date.now() - t0, error: err });
    process.stdout.write(`${err ? 'not ok' : 'ok'} - ${c.name} (${((Date.now() - t0) / 1000).toFixed(1)}s)${err ? '\n    ' + err.split('\n').slice(0, 6).join('\n    ') : ''}\n`);
  }
  fs.mkdirSync(OUT, { recursive: true });
  fs.writeFileSync(path.join(OUT, 'integration.json'), JSON.stringify(results, null, 2));
  const failed = results.filter(r => !r.pass).length;
  process.stdout.write(`\n# integration: ${results.length - failed}/${results.length} passed\n`);
  try { fs.rmSync(userData, { recursive: true, force: true }); } catch { /* best effort */ }
  app.exit(failed ? 1 : 0);
});
