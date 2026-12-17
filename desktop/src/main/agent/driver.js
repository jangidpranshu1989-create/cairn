// @ts-check
// Page driver: one per agent tab. It attaches the DevTools protocol (CDP) to the tab and gives the agent what plain
// webContents can't:
//  - JavaScript dialogs (alert/confirm/prompt/beforeunload) are answered instead of freezing every page script;
//    confirm() texts that look destructive are passed to the user first (policy callback).
//  - network tracking, so "ready" means no requests in flight for a quiet period (long-polls/websockets ignored);
//  - the main document's HTTP status and load errors;
//  - a deadline on every injected script, so a busy or hung renderer can never block the agent.
// If CDP can't be attached (e.g. DevTools already open on the tab) it degrades to webContents.isLoading() and the
// script deadlines still apply.
'use strict';
const { withTimeout, waitFor, TimeoutError } = require('./util');

const IGNORED_TYPES = new Set(['WebSocket', 'EventSource', 'Ping', 'CSPViolationReport', 'Preflight']);
const LONG_REQUEST_MS = 8000;      // a request open longer than this is treated as a long-poll/stream, not "loading"
const SCRIPT_TIMEOUT_MS = 12000;

/** @type {WeakMap<any, PageDriver>} */
const drivers = new WeakMap();

class PageDriver {
  /** @param {any} wc Electron webContents @param {{ onDialog?: (d: { type: string, message: string, url: string }) => Promise<{ accept: boolean, promptText?: string }> | { accept: boolean, promptText?: string }, logger?: any }} [opts] */
  constructor(wc, opts = {}) {
    this.wc = wc; this.opts = opts; this.cdp = false;
    /** @type {Map<string, { t: number, type: string, url: string }>} */ this.inflight = new Map();
    this.requests = 0; this.lastNet = Date.now();
    /** @type {{ url: string, status: number, error: string }} */ this.mainDoc = { url: '', status: 0, error: '' };
    /** @type {Array<{ type: string, message: string, accepted: boolean, at: number }>} */ this.dialogs = [];
    this.dialogOpen = false;
    this.onMessage = (/** @type {any} */ _e, /** @type {string} */ method, /** @type {any} */ p) => this.handle(method, p);
    this.onDetach = () => { this.cdp = false; this.inflight.clear(); };
    this.attach();
  }

  attach() {
    if (this.cdp || this.wc.isDestroyed()) return this.cdp;
    const dbg = this.wc.debugger;
    try {
      if (!dbg.isAttached()) dbg.attach('1.3');
      dbg.removeListener('message', this.onMessage); dbg.on('message', this.onMessage);
      dbg.removeListener('detach', this.onDetach); dbg.on('detach', this.onDetach);
      this.cdp = true;
      dbg.sendCommand('Page.enable').catch((/** @type {Error} */ e) => this.opts.logger?.warn('CDP Page.enable failed', { error: e.message }));
      dbg.sendCommand('Network.enable', { maxTotalBufferSize: 0, maxResourceBufferSize: 0 }).catch((/** @type {Error} */ e) => this.opts.logger?.warn('CDP Network.enable failed', { error: e.message }));
    } catch (e) {
      this.cdp = false;
      this.opts.logger?.warn('CDP attach failed; falling back to isLoading()', { error: /** @type {Error} */ (e).message });
    }
    return this.cdp;
  }

  /** @param {string} method @param {any} p */
  handle(method, p) {
    switch (method) {
      case 'Network.requestWillBeSent':
        if (IGNORED_TYPES.has(p.type)) return;
        if (p.redirectResponse && this.inflight.has(p.requestId)) { this.lastNet = Date.now(); return; }
        this.inflight.set(p.requestId, { t: Date.now(), type: p.type || '', url: String(p.request?.url || '').slice(0, 200) });
        this.requests++; this.lastNet = Date.now();
        if (p.type === 'Document' && p.frameId === p.loaderId) this.mainDoc = { url: p.request?.url || '', status: 0, error: '' };
        return;
      case 'Network.responseReceived':
        if (p.type === 'Document' && this.wc.mainFrame && p.response) {
          // Only the top-level document: its frameId equals the main frame's, which CDP reports as the loader's frame.
          if (!this.mainDoc.status || this.mainDoc.url === p.response.url) this.mainDoc = { url: p.response.url, status: p.response.status, error: '' };
        }
        this.lastNet = Date.now(); return;
      case 'Network.loadingFinished':
      case 'Network.loadingFailed':
        if (method === 'Network.loadingFailed' && this.inflight.get(p.requestId)?.type === 'Document' && !p.canceled) this.mainDoc.error = p.errorText || 'failed';
        this.inflight.delete(p.requestId); this.lastNet = Date.now(); return;
      case 'Page.javascriptDialogOpening': this.dialog(p); return;
      case 'Page.javascriptDialogClosed': this.dialogOpen = false; return;
      case 'Page.frameStartedLoading': this.lastNet = Date.now(); return;
      default:
    }
  }

  /** @param {{ type: string, message: string, url: string, defaultPrompt?: string }} p */
  async dialog(p) {
    this.dialogOpen = true;
    let decision = { accept: p.type !== 'prompt', promptText: undefined };
    try { if (this.opts.onDialog) decision = { ...decision, ...(await this.opts.onDialog({ type: p.type, message: String(p.message || ''), url: p.url })) }; }
    catch (e) { decision = { accept: false, promptText: undefined }; this.opts.logger?.warn('dialog policy failed; dismissing', { error: /** @type {Error} */ (e).message }); }
    this.dialogs.push({ type: p.type, message: String(p.message || '').slice(0, 300), accepted: !!decision.accept, at: Date.now() });
    if (this.dialogs.length > 20) this.dialogs.shift();
    try { await this.wc.debugger.sendCommand('Page.handleJavaScriptDialog', { accept: !!decision.accept, ...(decision.promptText != null ? { promptText: decision.promptText } : {}) }); }
    catch (e) { this.opts.logger?.warn('could not close dialog', { error: /** @type {Error} */ (e).message }); }
    this.dialogOpen = false;
  }

  /** Dialogs seen since index `from` (for tool results). @param {number} from */
  dialogsSince(from) { return this.dialogs.filter(d => d.at >= from); }

  /** Requests currently in flight that count for readiness. */
  pending() {
    const now = Date.now(); let n = 0;
    for (const r of this.inflight.values()) if (now - r.t < LONG_REQUEST_MS) n++;
    return n;
  }

  /** True when no counted request is in flight and the network has been quiet for quietMs. @param {number} quietMs */
  networkIdle(quietMs = 500) {
    if (!this.cdp) return !this.wc.isLoading();
    return this.pending() === 0 && Date.now() - this.lastNet >= quietMs;
  }

  /**
   * Waits until the page is usable: navigation finished, network idle, DOM stopped changing. Never throws on timeout;
   * returns what was still busy so the caller can tell the model.
   * @param {{ timeout?: number, quietMs?: number, domQuietMs?: number, signal?: AbortSignal }} [o]
   */
  async waitReady({ timeout = 10000, quietMs = 500, domQuietMs = 300, signal } = {}) {
    const t0 = Date.now(); const wc = this.wc;
    if (wc.isDestroyed()) return { ready: false, ms: 0, why: 'tab closed' };
    this.attach();
    const loaded = await waitFor(() => !wc.isLoading(), { timeout: Math.max(500, timeout * 0.8), interval: 80, signal });
    const net = await waitFor(() => this.networkIdle(quietMs), { timeout: Math.max(300, timeout - (Date.now() - t0)), interval: 80, signal });
    let dom = null;
    const left = timeout - (Date.now() - t0);
    if (left > 150) {
      dom = await this.evalMain(domQuietFn, [domQuietMs, Math.min(left, 3000)], { timeout: Math.min(left, 3000) + 1500 }).catch(() => null);
    }
    const ready = !!loaded && !!net && !!(dom && dom.quiet);
    const why = ready ? '' : [!loaded && 'still loading', !net && `${this.pending()} network request(s) pending`, !(dom && dom.quiet) && 'page content still changing'].filter(Boolean).join(', ');
    return { ready, ms: Date.now() - t0, why };
  }

  /**
   * Runs fn(...args) in the main frame's isolated world with a deadline.
   * @param {Function} fn @param {any[]} args @param {{ timeout?: number, prelude?: string }} [o]
   */
  async evalMain(fn, args = [], { timeout = SCRIPT_TIMEOUT_MS, prelude = '' } = {}) {
    if (this.wc.isDestroyed()) throw new Error('the tab was closed');
    const code = buildCode(fn, args, prelude);
    try { return await withTimeout(this.wc.executeJavaScriptInIsolatedWorld(WORLD, [{ code }], true), timeout, 'page script'); }
    catch (e) { throw scriptError(e, this); }
  }

  /**
   * Runs fn in a sub-frame (main world; Electron has no isolated world for WebFrameMain). @param {any} frame
   * @param {Function} fn @param {any[]} args @param {{ timeout?: number, prelude?: string }} [o]
   */
  async evalFrame(frame, fn, args = [], { timeout = SCRIPT_TIMEOUT_MS, prelude = '' } = {}) {
    if (!frame || frame.detached) throw new Error('the frame is gone (page changed) — call read_page again');
    const code = buildCode(fn, args, prelude);
    try { return await withTimeout(frame.executeJavaScript(code, true), timeout, 'frame script'); }
    catch (e) { throw scriptError(e, this); }
  }

  /** Sub-frames worth reading (same- and cross-origin), excluding the main frame. Max 8. */
  frames() {
    try {
      const main = this.wc.mainFrame;
      return main.framesInSubtree.filter((/** @type {any} */ f) => f !== main && !f.detached && /^https?:|^about:srcdoc/.test(f.url || '')).slice(0, 8);
    } catch { return []; }
  }
}

const WORLD = 1999;

/** @param {Function} fn @param {any[]} args @param {string} prelude */
function buildCode(fn, args, prelude) {
  const a = JSON.stringify(args);
  return prelude ? `(() => { const C = (${prelude})(); return (${fn.toString()})(C, ...${a}); })()` : `(${fn.toString()})(...${a})`;
}

/** @param {any} e @param {PageDriver} d */
function scriptError(e, d) {
  if (e instanceof TimeoutError) {
    return new Error(d.dialogOpen ? 'the page is showing a dialog that could not be closed' : 'the page did not respond (it may be busy or frozen). Try reload or another page');
  }
  const m = String(e?.message || e);
  if (/destroyed|navigat|context|frame was removed|Script failed to execute|disposed/i.test(m)) return Object.assign(new Error('the page navigated while reading it'), { navigated: true });
  return e instanceof Error ? e : new Error(m);
}

// In-page: resolves when no DOM mutation happened for quietMs (ignoring Cairn's own overlay and id attributes).
/** @param {number} quietMs @param {number} maxMs */
function domQuietFn(quietMs, maxMs) {
  return new Promise((resolve) => {
    const t0 = performance.now(); let n = 0; let done = false;
    /** @type {any} */ let timer = 0;
    const finish = (/** @type {boolean} */ quiet) => { if (done) return; done = true; mo.disconnect(); clearTimeout(timer); clearTimeout(cap); resolve({ quiet, mutations: n, readyState: document.readyState, ms: Math.round(performance.now() - t0) }); };
    const mo = new MutationObserver((list) => {
      const real = list.filter(r => !(r.type === 'attributes' && r.attributeName === 'data-cairn-id') && !(r.target instanceof Element && r.target.id === '__cairn_overlay') && !Array.from(r.addedNodes).some(x => x instanceof Element && x.id === '__cairn_overlay'));
      if (!real.length) return;
      n += real.length; clearTimeout(timer); timer = setTimeout(() => finish(document.readyState !== 'loading'), quietMs);
    });
    mo.observe(document.documentElement, { subtree: true, childList: true, attributes: true, characterData: true });
    timer = setTimeout(() => finish(document.readyState !== 'loading'), quietMs);
    /** @type {any} */ const cap = setTimeout(() => finish(false), maxMs);
  });
}

/** @param {any} wc @param {ConstructorParameters<typeof PageDriver>[1]} [opts] @returns {PageDriver} */
function driverFor(wc, opts) {
  let d = drivers.get(wc);
  if (!d) { d = new PageDriver(wc, opts); drivers.set(wc, d); }
  else if (opts) { d.opts = { ...d.opts, ...opts }; d.attach(); }
  return d;
}

module.exports = { PageDriver, driverFor, WORLD, buildCode, SCRIPT_TIMEOUT_MS };
