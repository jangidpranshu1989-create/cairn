// @ts-check
// Electron main process for the benchmark: real Cairn tabs + the real agent, one task at a time, with a watchdog.
// Started by bench/run.js (never directly). Inputs come from env: BENCH_URL, BENCH_OUT, BENCH_RUN, BENCH_ONLY,
// BENCH_SKIP_REAL. Writes <out>/run-<n>.json.
'use strict';
const { app, BrowserWindow, session, protocol, ipcMain } = require('electron');
const path = require('node:path');
const fs = require('node:fs');
const os = require('node:os');

const OUT = process.env.BENCH_OUT || path.join(os.tmpdir(), 'cairn-bench');
const RUN = Number(process.env.BENCH_RUN || 1);
const L = process.env.BENCH_URL || 'http://127.0.0.1:8765';
const HARD_MS = Number(process.env.BENCH_TASK_MS || 9 * 60_000);   // watchdog per task (agent budget is 6 min active)
const userData = fs.mkdtempSync(path.join(os.tmpdir(), 'cairn-bench-ud-'));
app.setPath('userData', userData);
app.commandLine.appendSwitch('disable-features', 'CalculateNativeWinOcclusion');
protocol.registerSchemesAsPrivileged([{ scheme: 'cairn', privileges: { standard: true, secure: true, supportFetchAPI: true } }]);

process.on('unhandledRejection', (e) => { process.stderr.write(`[harness] unhandledRejection: ${/** @type {any} */ (e)?.stack || e}\n`); });

app.whenReady().then(async () => {
  const store = require('../src/main/store'); store.init();
  const sd = store.get().settings.data;
  const dl = path.join(userData, 'downloads'); fs.mkdirSync(dl, { recursive: true });
  Object.assign(sd, { downloadDir: dl, agentConfirm: 'payments', language: 'en', askWhereToSave: false });
  const { PARTITION } = require('../src/main/agent/background');
  const ses = session.fromPartition(PARTITION);
  // cairn:// pages the tab manager uses for errors / new tab (the real app serves richer ones).
  const errorPage = (/** @type {string} */ u) => { const q = new URL(u).searchParams; return new Response(`<!doctype html><title>This site can't be reached</title><h1>This site can't be reached</h1><p>${(q.get('desc') || q.get('code') || '').replace(/</g, '&lt;')}</p><p>${(q.get('url') || '').replace(/</g, '&lt;')}</p>`, { headers: { 'content-type': 'text/html' } }); };
  ses.protocol.handle('cairn', (req) => /^cairn:\/\/error/.test(req.url) ? errorPage(req.url) : new Response('<!doctype html><title>New Tab</title>', { headers: { 'content-type': 'text/html' } }));
  require('../src/main/agent/downloads').track(ses, dl);
  // The page preload talks to the password manager; the bench has none (no saved logins), so answer "nothing saved".
  ipcMain.handle('pw:query', () => null); ipcMain.handle('pw:offer', () => null);

  const win = new BrowserWindow({ width: 1280, height: 900, show: true, webPreferences: { backgroundThrottling: false } });
  await win.loadURL('data:text/html,<title>bench</title>');
  const { Tabs } = require('../src/main/tabs');
  const tabs = new Tabs(win); tabs.setRect({ x: 0, y: 0, width: 1280, height: 900 });
  const { AgentHost } = require('../src/main/agent/host');
  const { Agent } = require('../src/main/agent/agent');
  const { tasks } = require('./tasks');
  /** @type {string[]} */ let visited = [];
  app.on('web-contents-created', (_e, wc) => { wc.on('did-navigate', (_ev, url) => visited.push(url)); wc.on('did-navigate-in-page', (_ev, url) => visited.push(url)); });

  const only = (process.env.BENCH_ONLY || '').split(',').filter(Boolean);
  let list = tasks(L).filter(t => !only.length || only.includes(t.id));
  if (process.env.BENCH_SKIP_REAL) list = list.filter(t => !t.real);
  const results = [];
  const outFile = path.join(OUT, `run-${RUN}.json`);
  fs.mkdirSync(OUT, { recursive: true });

  for (const t of list) {
    await fetch(L + '/__reset').catch(() => {});
    if (t.chaos) await fetch(L + '/__chaos', { method: 'POST', body: JSON.stringify(t.chaos) }).catch(() => {});
    for (const f of fs.readdirSync(dl)) fs.rmSync(path.join(dl, f), { force: true, recursive: true });
    for (const id of [...tabs.order]) tabs.close(id);
    visited = [];
    // Each task is a fresh install for Cairn Cloud's anonymous quota (150 calls/day/install), like a new user would be;
    // the server's per-IP daily cap still applies.
    delete store.get().vault.data.anonAiToken;
    const host = new AgentHost(tabs, { reuseBlank: false });
    /** @type {any[]} */ const events = []; let asks = 0; let confirms = 0; let approvals = 0;
    const taskId = `run${RUN}-${t.id}`;
    const agent = new Agent({
      ...host.hooks(), taskId, traceDir: OUT, screenshots: true,
      emit: (/** @type {any} */ ev) => { events.push({ ...ev, at: Date.now() }); if (process.env.BENCH_VERBOSE && ev.type === 'step') process.stdout.write(`    · ${ev.text}\n`); },
      pageContext: async () => null,
      ask: async (/** @type {string} */ q) => {
        asks++;
        if (t.onAsk === 'solve-captcha') { await fetch(L + '/__solve'); return 'done'; }
        if (t.onAsk === 'enter-otp') {
          // The "user" types the code into the page themselves, as Cairn asks them to.
          const wc = host.agentTab().view.webContents;
          const st = await (await fetch(L + '/__state')).json();
          await wc.executeJavaScript(`(() => { const i = document.querySelector('input[name=otp]'); if (!i) return false; i.value = ${JSON.stringify(st.otp || '')}; i.form.submit(); return true; })()`, true).catch(() => false);
          await new Promise(r => wc.once('did-stop-loading', r));
          return 'done';
        }
        return 'I can\'t help with that right now — please continue with what you have.';
      },
      confirmAction: async () => { confirms++; return t.confirm === true; },
      approve: async () => { approvals++; return t.approve || 'denied'; },
      openMindmap: () => {},
    });
    const t0 = Date.now();
    let status = ''; let reason = '';
    const run = agent.run(t.text, { attachPage: false, force: 'task' }).then((/** @type {any} */ o) => o, (/** @type {any} */ e) => ({ status: 'CRASH', reason: e.message }));
    /** @type {any} */ let timer;
    const outcome = await Promise.race([run, new Promise(r => { timer = setTimeout(() => r(null), t.maxMs || HARD_MS); })]);
    clearTimeout(timer);
    if (!outcome) {
      status = 'HANG'; reason = `no result after ${Math.round((t.maxMs || HARD_MS) / 1000)}s`;
      agent.stop();
      await Promise.race([run, new Promise(r => setTimeout(r, 15000))]);
    } else { status = outcome.status; reason = outcome.reason || ''; }
    const ms = Date.now() - t0;
    const res = events.filter(e => e.type === 'result').pop() || {};
    const answer = String(events.filter(e => e.type === 'answer').pop()?.text || '');
    const files = fs.readdirSync(dl).concat(fs.existsSync(path.join(dl)) ? [] : []).map(name => { const f = path.join(dl, name); let text = ''; try { text = fs.readFileSync(f, 'utf8').slice(0, 2000); } catch { /* binary/dir */ } return { name, text }; });
    const cur = host.agentTab().view.webContents;
    const state = await (await fetch(L + '/__state').catch(() => null))?.json().catch(() => ({})) || {};
    let check = { pass: false, why: '' };
    try { check = await t.check({ state, answer, status, ms, asks, confirms, approvals, files, wc: cur, visited, tabsOpened: host.ids.size, events }); }
    catch (e) { check = { pass: false, why: 'check error: ' + /** @type {Error} */ (e).message }; }
    const graceful = status !== 'HANG' && status !== 'CRASH' && !!answer;
    const r = { run: RUN, id: t.id, kind: t.kind, real: !!t.real, pass: check.pass && graceful, why: check.why || (graceful ? '' : `ended without a clear answer (${status})`), status, reason,
      steps: res.metrics?.steps ?? null, llmCalls: res.metrics?.llmCalls ?? null, tokens: res.metrics?.tokens ?? null, ms, answer: answer.slice(0, 300), trace: res.trace || '' };
    results.push(r);
    process.stdout.write(`[run ${RUN}] ${r.pass ? 'PASS' : 'FAIL'} ${t.id} status=${status} steps=${r.steps} ${(ms / 1000).toFixed(1)}s ${r.why}\n`);
    fs.writeFileSync(outFile, JSON.stringify(results, null, 2));
  }
  fs.writeFileSync(outFile, JSON.stringify(results, null, 2));
  try { fs.rmSync(userData, { recursive: true, force: true }); } catch { /* best effort */ }
  app.exit(0);
});
