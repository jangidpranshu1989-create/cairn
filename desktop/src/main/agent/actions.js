// @ts-check
// Reliable page actions for the agent. Every action:
//  1. waits for the target to be actionable (in view, not moving, enabled, not covered — dom.prepareFn);
//  2. clears what blocks it (cookie banner, overlay, Escape) when it is covered;
//  3. acts with one strategy, then VERIFIES that the page changed (URL, content, values, expanded state, dialog,
//     navigation) before moving on; if nothing changed it tries the next strategy (trusted mouse → script click →
//     keyboard), never more than once per strategy, and reports honestly when nothing had an effect;
//  4. waits for the page to be ready again (network idle + DOM quiet, bounded), never a fixed sleep.
'use strict';
const dom = require('./dom');
const { driverFor } = require('./driver');
const { waitFor } = require('./util');

const READY = { timeout: 8000, quietMs: 400, domQuietMs: 250 };
const EFFECT_MS = 1600;           // how long a click may take to show any effect before trying another strategy

/** @param {any} wc @param {{ timeout?: number, signal?: AbortSignal }} [o] */
function settle(wc, o = {}) {
  return driverFor(wc).waitReady({ ...READY, ...o }).catch((/** @type {Error} */ e) => ({ ready: false, ms: 0, why: e.message }));
}

/**
 * Waits up to ms for anything to change relative to `before` (ignoring focus moves), then for the page to settle.
 * @param {any} wc @param {any} before @param {{ ms?: number, signal?: AbortSignal }} [o]
 * @returns {Promise<{ change: string, ready: any }>}
 */
async function effect(wc, before, { ms = EFFECT_MS, signal } = {}) {
  const d = driverFor(wc);
  const req0 = d.requests; const open0 = wc.cairnOpened || 0; const dl0 = wc.cairnDownloads || 0;
  const change = await waitFor(async () => {
    if (wc.isDestroyed()) return 'the tab was closed';
    if ((wc.cairnOpened || 0) > open0) return 'opened a new tab';
    if ((wc.cairnDownloads || 0) > dl0) return `started downloading "${wc.cairnLastDownload?.name || 'a file'}"`;
    if (wc.isLoading()) return 'page is loading';
    const s = await dom.signature(wc);
    const c = dom.diff(before, s).split(', ').filter(x => x && !/^focus moved/.test(x)).join(', ');
    return c || null;
  }, { timeout: ms, interval: 120, signal });
  if (!change) {
    // A request was sent (e.g. "add to cart" via fetch) but the page hasn't reflected it yet: give it a bounded wait.
    if (d.requests > req0) {
      const r = await settle(wc, { timeout: 5000, signal });
      const s = await dom.signature(wc);
      const c = dom.diff(before, s).split(', ').filter(x => x && !/^focus moved/.test(x)).join(', ');
      return { change: c || 'sent a network request (no visible change yet)', ready: r };
    }
    return { change: '', ready: null };
  }
  if (change === 'opened a new tab') return { change, ready: null };
  if (/^started downloading/.test(change)) {
    const rec = wc.cairnLastDownload;
    await waitFor(() => rec && rec.state !== 'progressing', { timeout: 60000, interval: 200, signal });
    return { change: rec?.state === 'completed' ? `downloaded "${rec.name}" to ${rec.file}` : `download of "${rec?.name}" ${rec?.state || 'did not finish'}`, ready: null };
  }
  return { change, ready: wc.isDestroyed() ? null : await settle(wc, { signal }) };
}

/** Trusted mouse click at viewport CSS coordinates (main frame), scaled by the tab's zoom. @param {any} wc @param {number} x @param {number} y */
function mouse(wc, x, y) {
  const z = wc.getZoomFactor?.() || 1;
  const X = Math.round(x * z); const Y = Math.round(y * z);
  wc.sendInputEvent({ type: 'mouseMove', x: X, y: Y });
  wc.sendInputEvent({ type: 'mouseDown', x: X, y: Y, button: 'left', clickCount: 1 });
  wc.sendInputEvent({ type: 'mouseUp', x: X, y: Y, button: 'left', clickCount: 1 });
}

const KEYS = /** @type {Record<string, string>} */ ({ Enter: 'Return', Escape: 'Escape', Tab: 'Tab', ArrowDown: 'Down', ArrowUp: 'Up', ArrowLeft: 'Left', ArrowRight: 'Right', Backspace: 'Backspace', Space: 'Space', PageDown: 'PageDown', PageUp: 'PageUp' });
/** @param {any} wc @param {string} key */
function key(wc, key) {
  const k = KEYS[key] || key;
  wc.sendInputEvent({ type: 'keyDown', keyCode: k });
  if (key === 'Enter') wc.sendInputEvent({ type: 'char', keyCode: '\r' });
  if (key === 'Space') wc.sendInputEvent({ type: 'char', keyCode: ' ' });
  wc.sendInputEvent({ type: 'keyUp', keyCode: k });
}

/**
 * If the target is covered, tries to uncover it: consent banner → overlay close button → Escape. Returns notes and
 * the fresh prep.
 * @param {any} wc @param {any} t
 */
async function uncover(wc, t) {
  const notes = [];
  let p = t.prep;
  for (let i = 0; i < 3 && !p.ok && p.visible && p.coverInViewport && !t.frame; i++) {
    let did = '';
    if (i === 0) { const c = await dom.consent(wc); if (c) did = `dismissed cookie banner ("${c}")`; }
    if (!did && i <= 1) { const c = await dom.closeOverlay(wc, p.x, p.y).catch(() => ''); if (c) did = `closed overlay ("${c}")`; }
    if (!did) { key(wc, 'Escape'); did = 'pressed Escape to close an overlay'; }
    notes.push(did);
    await settle(wc, { timeout: 2500 });
    p = await dom.prepare(wc, t.frame, t.id);
    if (p.error) break;
  }
  return { notes, prep: p };
}

/**
 * Clicks a resolved target (see dom.target) and verifies the effect.
 * @param {any} wc @param {any} t @param {{ signal?: AbortSignal }} [o]
 * @returns {Promise<{ ok: boolean, strategy?: string, change?: string, error?: string, notes: string[], ready?: any }>}
 */
async function click(wc, t, { signal } = {}) {
  const notes = t.refound ? ['element was re-rendered; matched it again by its label'] : [];
  if (!t.prep.visible) notes.push('element is not visible; using a script click');
  else if (!t.prep.enabled) return { ok: false, notes, error: `"${t.prep.text || t.prep.tag}" is disabled. Something else must be done first (fill required fields, tick a box, select an option) — read_page to see what.` };
  let p = t.prep;
  if (p.visible && !p.ok && p.coverInViewport) {
    const u = await uncover(wc, t); notes.push(...u.notes); p = u.prep;
    if (p.error) return { ok: false, notes, error: 'the element disappeared while closing the overlay — call read_page' };
    if (!p.ok) notes.push(`still covered by ${p.cover || 'another element'}; trying a script click`);
  }
  const strategies = t.frame || !p.visible || !p.ok ? ['script', 'keyboard'] : ['mouse', 'script', 'keyboard'];
  const before = await dom.signature(wc);
  const tried = [];
  for (const s of strategies) {
    if (signal?.aborted) break;
    if (s === 'keyboard' && !/^(button|a|summary|input)$/.test(p.tag) && !/button|link|tab|menuitem|option|checkbox|radio/.test(p.role)) break;
    try {
      if (s === 'mouse') { await dom.overlay(wc, 'click', p.x, p.y, (p.text || '').slice(0, 30)); mouse(wc, p.x, p.y); }
      else if (s === 'script') { if (!(await dom.jsClick(wc, t.frame, t.id))) { tried.push(s); break; } }
      else { if (!(await dom.focus(wc, t.frame, t.id, false))) break; key(wc, p.tag === 'input' && /checkbox|radio/.test(p.type) ? 'Space' : 'Enter'); }
    } catch (e) {
      // The page navigating mid-click means the click worked.
      if (/** @type {any} */ (e).navigated) return { ok: true, strategy: s, change: 'page navigated', notes, ready: await settle(wc, { signal }) };
      notes.push(`${s} click failed: ${/** @type {Error} */ (e).message}`); continue;
    }
    tried.push(s);
    const eff = await effect(wc, before, { signal });
    if (eff.change) return { ok: true, strategy: s, change: eff.change, notes, ready: eff.ready };
  }
  return { ok: true, strategy: tried.join('→'), change: '', notes: [...notes, `no visible change after ${tried.join(', ') || 'click'} — the click may need something else first, or its effect is not visible`] };
}

/**
 * Types into a resolved target: focus + select-all + insertText (like a user); verifies the value; falls back to the
 * native value setter (React/Vue friendly). Never echoes sensitive values.
 * @param {any} wc @param {any} t @param {string} text
 */
async function type(wc, t, text) {
  const p = t.prep;
  if (!p.visible) return { ok: false, error: 'the field is not visible — scroll or open the section that contains it, then read_page' };
  if (!p.enabled) return { ok: false, error: 'the field is disabled or read-only' };
  if (!p.editable && !/^(select)$/.test(p.tag)) return { ok: false, error: `element is a ${p.tag}, not a text field — pick an input from read_page` };
  const notes = [];
  if (!p.ok && p.coverInViewport && !t.frame) { const u = await uncover(wc, t); notes.push(...u.notes); }
  let focused = await dom.focus(wc, t.frame, t.id, true);
  if (!focused && !t.frame && p.ok) { mouse(wc, p.x, p.y); focused = await dom.focus(wc, t.frame, t.id, true); }
  let strategy = 'keyboard';
  if (focused) {
    if (text === '') key(wc, 'Backspace'); else wc.insertText(String(text));
  }
  const ok = await waitFor(async () => { const v = await dom.readValue(wc, t.frame, t.id); return v !== null && norm(v) === norm(text) ? true : null; }, { timeout: 600, interval: 80 });
  if (!ok) {
    strategy = 'value-setter';
    await dom.setValue(wc, t.frame, t.id, String(text));
    const v = await dom.readValue(wc, t.frame, t.id);
    if (v === null) return { ok: false, notes, error: 'the field disappeared while typing — call read_page' };
    if (norm(v) !== norm(text)) {
      // Masked/formatted inputs (phone, card, dates) legitimately reformat; accept if the digits/letters are there.
      const loose = (/** @type {string} */ s) => s.replace(/[^\p{L}\p{N}]/gu, '').toLowerCase();
      if (!loose(v).includes(loose(text)) && !(p.sensitive && v.length >= text.length)) return { ok: false, notes, error: `the field did not accept the text (it now contains ${p.sensitive ? `${v.length} characters` : `"${v.slice(0, 60)}"`}). It may limit length or format` };
      notes.push('the field reformatted the text');
    }
  }
  return { ok: true, strategy, notes };
}
const norm = (/** @type {string} */ s) => String(s).replace(/\r\n/g, '\n').trim();

/** Submits the form of a field: Enter, then verify; falls back to form.requestSubmit(). @param {any} wc @param {any} t @param {{ signal?: AbortSignal }} [o] */
async function submit(wc, t, { signal } = {}) {
  const before = await dom.signature(wc);
  await dom.focus(wc, t.frame, t.id, false).catch(() => false);
  key(wc, 'Enter');
  let eff = await effect(wc, before, { ms: 2000, signal });
  if (eff.change && !/^form values changed$/.test(eff.change)) return { ok: true, strategy: 'enter', change: eff.change };
  let r = null;
  try { r = await dom.submitForm(wc, t.frame, t.id); } catch (e) { if (/** @type {any} */ (e).navigated) return { ok: true, strategy: 'form-submit', change: 'page navigated' }; throw e; }
  if (!r) return { ok: true, strategy: 'enter', change: eff.change || '', note: 'pressed Enter; no form to submit and no visible change' };
  eff = await effect(wc, before, { ms: 2500, signal });
  return { ok: true, strategy: 'form-submit', change: eff.change || '' };
}

/**
 * Navigates the tab with a deadline and reports real failures (DNS, refused, HTTP errors) instead of "Opened".
 * @param {any} wc @param {string} url @param {{ timeout?: number, signal?: AbortSignal }} [o]
 * @returns {Promise<{ ok: boolean, url: string, title: string, status: number, error?: string, ready?: any, consent?: string }>}
 */
async function navigate(wc, url, { timeout = 25000, signal } = {}) {
  const d = driverFor(wc);
  d.mainDoc = { url, status: 0, error: '' };
  /** @type {string} */ let error = '';
  const failed = (/** @type {any} */ _e, /** @type {number} */ code, /** @type {string} */ desc, /** @type {string} */ vurl, /** @type {boolean} */ isMain) => { if (isMain && code !== -3) error = `${desc || 'load failed'} (${code})`; };
  wc.on('did-fail-load', failed);
  try {
    const load = wc.loadURL(url).then(() => '', (/** @type {any} */ e) => String(e?.code || e?.message || e));
    const res = await Promise.race([load, new Promise(r => setTimeout(() => r('TIMEOUT'), timeout))]);
    if (res === 'TIMEOUT') {
      // Still loading after the deadline: stop it and keep whatever rendered (many sites never finish loading ads).
      const partial = await dom.signature(wc).catch(() => null);
      if (!partial || partial.error || !partial.tl) { try { wc.stop(); } catch { /* destroyed */ } return { ok: false, url: wc.getURL(), title: wc.getTitle(), status: d.mainDoc.status, error: `the page did not load within ${Math.round(timeout / 1000)}s` }; }
      try { wc.stop(); } catch { /* destroyed */ }
    } else if (res && !/ERR_ABORTED/.test(String(res))) error = error || String(res);
  } finally { wc.removeListener('did-fail-load', failed); }
  if (!error && d.mainDoc.error && !/ERR_ABORTED/.test(d.mainDoc.error)) error = d.mainDoc.error;
  if (error) return { ok: false, url, title: '', status: d.mainDoc.status, error: friendlyNetError(error) };
  const ready = await settle(wc, { timeout: 10000, signal });
  const consent = await dom.consent(wc).catch(() => '');
  if (consent) await settle(wc, { timeout: 2500, signal });
  const status = d.mainDoc.status;
  return { ok: status < 400, url: wc.getURL(), title: wc.getTitle(), status, ready, consent, ...(status >= 400 ? { error: `the server answered HTTP ${status}` } : {}) };
}
/** @param {string} e */
function friendlyNetError(e) {
  if (/NAME_NOT_RESOLVED|NAME_RESOLUTION/.test(e)) return `the site's address could not be found (DNS) — check the URL [${e}]`;
  if (/CONNECTION_REFUSED|CONNECTION_RESET|CONNECTION_CLOSED|EMPTY_RESPONSE/.test(e)) return `the site refused or dropped the connection [${e}]`;
  if (/TIMED_OUT/.test(e)) return `the site did not answer in time [${e}]`;
  if (/INTERNET_DISCONNECTED|NETWORK_CHANGED/.test(e)) return `no internet connection [${e}]`;
  if (/CERT|SSL/.test(e)) return `the site's security certificate is invalid [${e}]`;
  return e;
}

/** Scroll and report whether the page actually moved. @param {any} wc @param {string} dir */
async function scroll(wc, dir) {
  const r = await dom.scroll(wc, dir);
  // Infinite lists load on scroll: wait (bounded) for the new items' network + DOM to settle.
  await settle(wc, { timeout: 4000 });
  const after = await dom.run(wc, () => document.getElementsByTagName('*').length).catch(() => r.n);
  return { ...r, grew: after - r.n };
}

/** Goes back with verification. @param {any} wc @param {{ signal?: AbortSignal }} [o] */
/** @param {any} wc @param {{ signal?: AbortSignal }} [o] @returns {Promise<{ ok: boolean, url?: string, ready?: any, error?: string }>} */
async function back(wc, { signal } = {}) {
  const h = wc.navigationHistory;
  if (!h.canGoBack()) return { ok: false, error: 'there is no previous page in this tab' };
  const from = wc.getURL();
  h.goBack();
  await waitFor(() => wc.getURL() !== from || wc.isLoading(), { timeout: 3000, interval: 80, signal });
  const ready = await settle(wc, { signal });
  return { ok: wc.getURL() !== from, url: wc.getURL(), ready, ...(wc.getURL() === from ? { error: 'the page did not go back (it may block it)' } : {}) };
}

module.exports = { click, type, submit, navigate, scroll, back, settle, effect, mouse, key, friendlyNetError, KEYS };
