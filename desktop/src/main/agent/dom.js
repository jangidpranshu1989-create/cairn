// @ts-check
// Scripts injected into web pages, and the node-side helpers that run them.
// Main-frame scripts run in an isolated world (pages can't tamper with them); sub-frame scripts run through
// WebFrameMain (cross-origin iframes included). Every call has a deadline (see driver.js), so a hung page can't block
// the agent. Element targeting understands open shadow roots and iframes, and keeps a descriptor of every element it
// numbered so a stale id (SPA re-render) can be re-found by tag/label/name instead of failing.
'use strict';
const { driverFor, WORLD } = require('./driver');
const { waitFor } = require('./util');

// ---------- In-page helper library (serialised into every script that needs it as `C`) ----------
function preludeFn() {
  const clean = (/** @type {any} */ t, n = 80) => String(t || '').replace(/\s+/g, ' ').trim().slice(0, n);
  /** querySelectorAll that also searches open shadow roots. @param {string} sel @param {any} [root] */
  const deepAll = (sel, root = document) => {
    /** @type {Element[]} */ const out = [];
    const visit = (/** @type {any} */ r) => { r.querySelectorAll(sel).forEach((/** @type {Element} */ e) => out.push(e)); r.querySelectorAll('*').forEach((/** @type {Element} */ e) => { if (e.shadowRoot) visit(e.shadowRoot); }); };
    visit(root); return out;
  };
  const parentOf = (/** @type {any} */ n) => n.parentElement || (n.parentNode && n.parentNode.host) || null;
  const containsDeep = (/** @type {any} */ a, /** @type {any} */ b) => { for (let n = b; n; n = parentOf(n)) if (n === a) return true; return false; };
  const deepPoint = (/** @type {number} */ x, /** @type {number} */ y) => { let el = document.elementFromPoint(x, y); while (el && el.shadowRoot) { const inner = el.shadowRoot.elementFromPoint(x, y); if (!inner || inner === el) break; el = inner; } return el; };
  const visible = (/** @type {any} */ el) => {
    if (!el || !el.getBoundingClientRect) return false;
    const r = el.getBoundingClientRect(); if (r.width < 2 || r.height < 2) return false;
    const s = getComputedStyle(el); return s.visibility !== 'hidden' && s.display !== 'none' && Number(s.opacity) > 0.05;
  };
  const label = (/** @type {any} */ el) => clean(el.getAttribute('aria-label') || el.innerText || (el.tagName === 'INPUT' && /^(submit|button|reset)$/i.test(el.type) ? el.value : '') || el.getAttribute('title') || el.getAttribute('alt') || el.querySelector?.('img')?.alt || '', 80);
  const describe = (/** @type {any} */ el) => el ? `${el.tagName.toLowerCase()}${el.id ? '#' + el.id : ''}${typeof el.className === 'string' && el.className.trim() ? '.' + el.className.trim().split(/\s+/)[0] : ''}${label(el) ? ` "${clean(label(el), 40)}"` : ''}` : 'nothing';
  const byId = (/** @type {any} */ id) => deepAll(`[data-cairn-id="${String(id).replace(/"/g, '')}"]`)[0] || null;
  const enabled = (/** @type {any} */ el) => !el.disabled && el.getAttribute('aria-disabled') !== 'true' && !el.closest?.('fieldset[disabled]');
  const sensitive = (/** @type {any} */ el) => el.type === 'password' || /^cc-|one-time-code/.test(el.autocomplete || '') || /card.?num|cvv|cvc|security.?code|\bpin\b|expiry|exp.?date|otp/i.test(`${el.name} ${el.id} ${el.placeholder || ''} ${el.getAttribute?.('aria-label') || ''}`);
  /** Is the element the thing actually under its centre (or a few inner points)? */
  const hit = (/** @type {any} */ el) => {
    const r = el.getBoundingClientRect();
    const pts = [[0.5, 0.5], [0.3, 0.5], [0.7, 0.5], [0.5, 0.3], [0.5, 0.7], [0.15, 0.5], [0.85, 0.5]];
    let cover = null;
    for (const [fx, fy] of pts) {
      const x = r.left + r.width * fx, y = r.top + r.height * fy;
      if (x < 0 || y < 0 || x >= innerWidth || y >= innerHeight) continue;
      const h = deepPoint(x, y);
      if (!h) continue;
      if (h === el || containsDeep(el, h) || containsDeep(h, el) || (h.tagName === 'LABEL' && /** @type {any} */ (h).control === el)) return { ok: true, x: Math.round(x), y: Math.round(y) };
      cover = cover || h;
    }
    return { ok: false, x: Math.round(r.left + r.width / 2), y: Math.round(r.top + r.height / 2), cover: describe(cover), coverInViewport: !!cover };
  };
  /** djb2 string hash */
  const hash = (/** @type {string} */ s) => { let h = 5381; for (let i = 0; i < s.length; i++) h = ((h << 5) + h + s.charCodeAt(i)) | 0; return h >>> 0; };
  const deepText = (/** @type {number} */ max) => {
    let t = document.body ? document.body.innerText || '' : '';
    if (t.length < max) for (const h of deepAll('*').filter(e => e.shadowRoot && e.id !== '__cairn_overlay')) {
      const st = clean(Array.from(/** @type {any} */ (h.shadowRoot).children).map((/** @type {any} */ c) => c.innerText || c.textContent || '').join(' '), 1500);
      if (st && !t.includes(st.slice(0, 40))) t += '\n' + st;
      if (t.length > max) break;
    }
    return t;
  };
  /** Fixed/sticky boxes near the top of the tree (banners, toasts, modals without semantic markup). */
  const fixedBoxes = () => Array.from(document.querySelectorAll('body > *, body > * > *, body > * > * > *')).filter((e) => {
    const p = getComputedStyle(e).position; return (p === 'fixed' || p === 'sticky') && visible(e);
  }).slice(0, 30);
  return { clean, deepAll, parentOf, containsDeep, deepPoint, visible, label, describe, byId, enabled, sensitive, hit, hash, deepText, fixedBoxes };
}
const PRELUDE = preludeFn.toString();

// ---------- Page snapshot for the agent ----------
/** @param {any} C @param {number} maxText @param {number} startId @param {number} maxEls */
function snapshotFn(C, maxText, startId, maxEls) {
  const sel = 'a[href],button,input:not([type=hidden]),textarea,select,summary,[role=button],[role=link],[role=tab],[role=menuitem],[role=checkbox],[role=radio],[role=option],[role=combobox],[role=searchbox],[role=switch],[contenteditable=true],[contenteditable=""],[onclick],[tabindex]:not([tabindex="-1"])';
  C.deepAll('[data-cairn-id]').forEach((/** @type {Element} */ e) => e.removeAttribute('data-cairn-id'));
  const vh = innerHeight;
  const seen = new Set();
  const all = C.deepAll(sel).filter((/** @type {any} */ e) => { if (seen.has(e) || !C.visible(e) || e.closest?.('#__cairn_overlay')) return false; seen.add(e); return true; });
  // Prioritise elements in / near the viewport, then present them in reading order (top → bottom, left → right).
  const rect = new Map(all.map((/** @type {Element} */ e) => [e, e.getBoundingClientRect()]));
  all.sort((/** @type {Element} */ a, /** @type {Element} */ b) => Math.abs(rect.get(a).top - vh / 3) - Math.abs(rect.get(b).top - vh / 3));
  const picked = all.slice(0, maxEls);
  picked.sort((/** @type {Element} */ a, /** @type {Element} */ b) => { const ra = rect.get(a), rb = rect.get(b); return Math.round(ra.top / 6) - Math.round(rb.top / 6) || ra.left - rb.left; });
  const lines = []; const items = [];
  // Identical labels ("Add to cart" × 6) are ambiguous: tell the model which item each one belongs to, from the
  // nearest ancestor that has other text (the product card / table row).
  const labCount = new Map();
  picked.forEach((/** @type {any} */ e) => { const l = C.label(e).toLowerCase(); if (l) labCount.set(l, (labCount.get(l) || 0) + 1); });
  const context = (/** @type {any} */ el, /** @type {string} */ lab) => {
    let p = C.parentOf(el);
    for (let d = 0; p && d < 6 && p !== document.body; d++, p = C.parentOf(p)) {
      const t = C.clean(String(p.innerText || '').replace(lab, ' '), 200);
      if (t.length >= 3) return C.clean(t, 50);
    }
    return '';
  };
  for (let i = 0; i < picked.length; i++) {
    const el = /** @type {any} */ (picked[i]);
    const id = startId + i;
    el.setAttribute('data-cairn-id', String(id));
    const tag = el.tagName.toLowerCase();
    const role = el.getAttribute('role') || '';
    const lab = C.label(el);
    const r = rect.get(el);
    const where = r.bottom < 0 ? ' (above)' : r.top > vh ? ' (below)' : '';
    const shadow = el.getRootNode() !== document ? ' (shadow)' : '';
    const dis = !C.enabled(el) ? ' disabled' : '';
    const ctxText = lab && (labCount.get(lab.toLowerCase()) || 0) > 1 && tag !== 'input' && tag !== 'textarea' && tag !== 'select' ? context(el, lab) : '';
    const inCtx = ctxText ? ` (in: ${ctxText})` : '';
    const item = { id, tag, role, label: lab.slice(0, 60), name: el.getAttribute('name') || '', type: el.type || '', ph: el.getAttribute('placeholder') || '', href: '' };
    if (tag === 'input' || tag === 'textarea' || tag === 'select') {
      const type = el.type || tag;
      const ph = C.clean(el.placeholder || el.getAttribute('aria-label') || (el.labels && el.labels[0] && el.labels[0].innerText) || el.name || '', 50);
      const val = C.sensitive(el) ? (el.value ? '••••' : '') : C.clean(el.value, 40);
      let extra = '';
      if (tag === 'select') extra = ' options=' + JSON.stringify([...el.options].slice(0, 15).map((/** @type {any} */ o) => C.clean(o.text, 30))) + (el.selectedOptions && el.selectedOptions[0] ? ` selected="${C.clean(el.selectedOptions[0].text, 30)}"` : '');
      if (type === 'checkbox' || type === 'radio') extra = el.checked ? ' checked' : ' unchecked';
      lines.push(`[${id}] ${tag} type=${type}${ph ? ` "${ph}"` : ''}${val ? ` value="${val}"` : ''}${extra}${el.required ? ' required' : ''}${dis}${where}${shadow}`);
    } else if (tag === 'a') {
      let href = el.getAttribute('href') || '';
      try { const u = new URL(href, location.href); href = (u.origin !== location.origin ? u.host : '') + u.pathname.slice(0, 60) + (u.search ? u.search.slice(0, 30) : ''); } catch { /* keep raw */ }
      item.href = href;
      lines.push(`[${id}] link "${lab}"${inCtx} -> ${href}${el.target === '_blank' ? ' (new tab)' : ''}${where}${shadow}`);
    } else {
      const state = role === 'checkbox' || role === 'switch' || role === 'radio' ? (el.getAttribute('aria-checked') === 'true' ? ' checked' : ' unchecked') : '';
      lines.push(`[${id}] ${role || tag} "${lab}"${inCtx}${state}${dis}${where}${shadow}`);
    }
    items.push(item);
  }
  const modal = C.deepAll('[role=dialog],[role=alertdialog],[aria-modal=true],dialog[open]').find((/** @type {any} */ e) => C.visible(e));
  const consent = C.deepAll('[id*=cookie i],[class*=cookie i],[id*=consent i],[class*=consent i],#onetrust-banner-sdk,#CybotCookiebotDialog').concat(C.fixedBoxes()).find((/** @type {any} */ e) => C.visible(e) && /cookie|consent/i.test(e.innerText || '') && (e.innerText || '').length < 3000);
  return {
    url: location.href, title: document.title,
    scroll: { y: Math.round(scrollY), max: Math.max(0, document.documentElement.scrollHeight - innerHeight) },
    lines, items, total: all.length, text: C.clean(C.deepText(maxText), maxText),
    modal: modal ? C.clean(C.label(modal) || modal.innerText, 100) : '', consent: !!consent,
  };
}

// ---------- Element actions (all take C first) ----------
/** Scrolls the element into view, waits until it stops moving, then reports whether it can be clicked. */
async function prepareFn(/** @type {any} */ C, /** @type {any} */ id, /** @type {number} */ waitEnabledMs) {
  const el = C.byId(id);
  if (!el) return { error: 'gone' };
  el.scrollIntoView({ block: 'center', inline: 'center', behavior: 'instant' });
  // Wait for the box to stop moving (layout shifts, animations) — compared every 50 ms, at most ~800 ms.
  let last = el.getBoundingClientRect(); let stable = 0;
  for (let i = 0; i < 16 && stable < 2; i++) {
    await new Promise(r => setTimeout(r, 50));
    const r = el.getBoundingClientRect();
    stable = Math.abs(r.top - last.top) < 1 && Math.abs(r.left - last.left) < 1 && Math.abs(r.width - last.width) < 1 ? stable + 1 : 0; last = r;
  }
  // A disabled control is often enabled a moment later (async validation). Wait for that, bounded.
  const t0 = Date.now();
  while (!C.enabled(el) && Date.now() - t0 < waitEnabledMs) await new Promise(r => setTimeout(r, 100));
  const tag = el.tagName.toLowerCase();
  const form = el.form || el.closest?.('form');
  const h = C.visible(el) ? C.hit(el) : { ok: false, x: 0, y: 0, cover: '', coverInViewport: false };
  return {
    ...h, visible: C.visible(el), enabled: C.enabled(el), tag, type: el.type || '', role: el.getAttribute('role') || '',
    text: C.clean(el.innerText || el.value || el.getAttribute('aria-label') || el.getAttribute('title') || '', 120),
    sensitive: C.sensitive(el), href: el.href || '', target: el.target || '', checked: !!el.checked,
    submit: !!form && (tag === 'button' && (el.type || 'submit') === 'submit' || (tag === 'input' && /^(submit|image)$/i.test(el.type))),
    editable: /^(input|textarea)$/.test(tag) || el.isContentEditable,
  };
}
/** Script click with the pointer/mouse events frameworks listen for. */
function jsClickFn(/** @type {any} */ C, /** @type {any} */ id) {
  const el = C.byId(id); if (!el) return false;
  const r = el.getBoundingClientRect(); const o = { bubbles: true, cancelable: true, composed: true, clientX: r.left + r.width / 2, clientY: r.top + r.height / 2, button: 0 };
  try { el.dispatchEvent(new PointerEvent('pointerdown', o)); el.dispatchEvent(new MouseEvent('mousedown', o)); el.focus?.(); el.dispatchEvent(new PointerEvent('pointerup', o)); el.dispatchEvent(new MouseEvent('mouseup', o)); } catch { /* old engines */ }
  el.click();
  return true;
}
/** Page signature used to verify that an action changed something. */
function sigFn(/** @type {any} */ C) {
  const vals = C.deepAll('input,textarea,select').map((/** @type {any} */ e) => `${e.value}|${e.checked ? 1 : 0}`).join(',');
  const a = /** @type {any} */ (document.activeElement);
  const text = C.deepText(30000);
  const open = C.deepAll('[aria-expanded=true],[aria-selected=true],[aria-checked=true],details[open],dialog[open]').length;
  const ov = document.getElementById('__cairn_overlay');
  return { url: location.href, title: document.title, n: document.getElementsByTagName('*').length - (ov ? ov.getElementsByTagName('*').length + 1 : 0), th: C.hash(text), tl: text.length, sy: Math.round(scrollY), act: a ? C.describe(a) : '', vh: C.hash(vals), open };
}
function focusFn(/** @type {any} */ C, /** @type {any} */ id, /** @type {boolean} */ clear) {
  const el = C.byId(id); if (!el) return false;
  el.scrollIntoView({ block: 'center', behavior: 'instant' });
  el.focus();
  if (clear) {
    if ('value' in el) { try { el.select?.(); } catch { /* number inputs */ } }
    else if (el.isContentEditable) { const r = document.createRange(); r.selectNodeContents(el); const s = getSelection(); s?.removeAllRanges(); s?.addRange(r); }
  }
  return document.activeElement === el || C.containsDeep(el, document.activeElement) || !!(el.getRootNode && el.getRootNode().activeElement === el);
}
function readValueFn(/** @type {any} */ C, /** @type {any} */ id) {
  const el = C.byId(id); if (!el) return null;
  return 'value' in el && !el.isContentEditable ? String(el.value) : String(el.innerText || el.textContent || '');
}
/** Sets a value the way React/Vue expect (native setter + input/change events). */
function setValueFn(/** @type {any} */ C, /** @type {any} */ id, /** @type {string} */ text) {
  const el = C.byId(id); if (!el) return false;
  el.focus?.();
  if (el.isContentEditable) { el.textContent = text; }
  else {
    if (!/^(INPUT|TEXTAREA|SELECT)$/.test(el.tagName)) return false;
    const proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : el.tagName === 'SELECT' ? HTMLSelectElement.prototype : HTMLInputElement.prototype;
    const set = Object.getOwnPropertyDescriptor(proto, 'value')?.set;
    if (set) set.call(el, text); else el.value = text;
  }
  el.dispatchEvent(new InputEvent('input', { bubbles: true, composed: true, data: text, inputType: 'insertText' }));
  el.dispatchEvent(new Event('change', { bubbles: true }));
  return true;
}
function submitFormFn(/** @type {any} */ C, /** @type {any} */ id) {
  const el = C.byId(id); const f = el && (el.form || el.closest?.('form'));
  if (!f) return false;
  if (f.requestSubmit) f.requestSubmit(); else f.submit();
  return true;
}
/** Finds the best visible element for a label. Marks it with data-cairn-id=<tag> and returns its id. */
function findByTextFn(/** @type {any} */ C, /** @type {string} */ text, /** @type {string} */ tagId) {
  const norm = (/** @type {string} */ s) => String(s || '').toLowerCase().replace(/[\s\u00a0]+/g, ' ').replace(/[“”"'’`]/g, '').trim();
  const t = norm(text);
  if (!t) return null;
  const INTERACTIVE = 'button,a,[role=button],input[type=submit],input[type=button],input[type=reset],[role=link],[role=menuitem],[role=tab],[role=option],[role=checkbox],[role=radio],[role=switch],summary,label,[onclick]';
  const words = t.split(' ').filter(w => w.length > 1);
  const cands = C.deepAll(INTERACTIVE + ',span,div,li,td,p,h1,h2,h3,h4,strong,b')
    .filter((/** @type {any} */ e) => C.visible(e) && !e.closest?.('#__cairn_overlay'))
    .map((/** @type {any} */ e) => {
      const s = norm(e.getAttribute('aria-label') || e.innerText || e.value || e.getAttribute('title') || '');
      if (!s || s.length > 200) return null;
      const score = s === t ? 0 : s.startsWith(t) ? 1 : s.includes(t) ? 2 : words.length > 1 && words.every(w => s.includes(w)) ? 3 : -1;
      if (score < 0) return null;
      const inter = e.matches(INTERACTIVE) ? 0 : 1;
      return { e, s, score, inter };
    }).filter(Boolean);
  cands.sort((/** @type {any} */ a, /** @type {any} */ b) => a.score - b.score || a.inter - b.inter || a.s.length - b.s.length);
  const best = cands[0]; if (!best) return null;
  // A matching <span>/<div> inside a button or link: click the control, not the text.
  let el = best.e;
  const ctl = el.closest?.('button,a,[role=button],[role=link],[role=menuitem],[role=tab],[role=option],label,summary');
  if (best.inter && ctl && C.visible(ctl)) el = ctl;
  const have = el.getAttribute('data-cairn-id');
  if (have) tagId = have; else el.setAttribute('data-cairn-id', tagId);
  return { id: tagId, text: C.clean(best.s, 120), exact: best.score === 0 };
}
/** Re-finds a stale element by the descriptor recorded at snapshot time. */
function refindFn(/** @type {any} */ C, /** @type {any} */ d, /** @type {string} */ tagId) {
  const cands = C.deepAll(d.tag).filter((/** @type {any} */ e) => C.visible(e) && !e.hasAttribute('data-cairn-id'));
  const score = (/** @type {any} */ e) => {
    let s = 0;
    if (d.label && C.label(e).slice(0, 60) === d.label) s += 4;
    if (d.name && e.getAttribute('name') === d.name) s += 3;
    if (d.ph && e.getAttribute('placeholder') === d.ph) s += 2;
    if (d.type && e.type === d.type) s += 1;
    if (d.role && e.getAttribute('role') === d.role) s += 1;
    return s;
  };
  const best = cands.map((/** @type {any} */ e) => ({ e, s: score(e) })).sort((/** @type {any} */ a, /** @type {any} */ b) => b.s - a.s)[0];
  if (!best || best.s < 3) return null;
  best.e.setAttribute('data-cairn-id', tagId);
  return { id: tagId };
}
function selectFn(/** @type {any} */ C, /** @type {any} */ id, /** @type {string} */ value) {
  const el = C.byId(id);
  if (!el) return { error: 'gone' };
  if (el.tagName !== 'SELECT') return { error: 'not a select' };
  const v = String(value).toLowerCase().trim();
  const opts = [...el.options];
  const opt = opts.find(o => o.text.toLowerCase().trim() === v || o.value.toLowerCase() === v) || opts.find(o => o.text.toLowerCase().includes(v));
  if (!opt) return { error: 'option not found', options: opts.slice(0, 20).map(o => o.text.trim()) };
  const set = Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, 'value')?.set;
  if (set) set.call(el, opt.value); else el.value = opt.value;
  el.dispatchEvent(new Event('input', { bubbles: true }));
  el.dispatchEvent(new Event('change', { bubbles: true }));
  return { selected: opt.text.trim(), ok: el.value === opt.value };
}
/** Scrolls the page, or the main scrollable container when the page itself doesn't scroll (feeds, chat panes). */
function scrollFn(/** @type {any} */ C, /** @type {string} */ dir) {
  const doc = document.scrollingElement || document.documentElement;
  let target = /** @type {any} */ (doc);
  if (doc.scrollHeight <= innerHeight + 10) {
    const boxes = C.deepAll('*').filter((/** @type {any} */ e) => { if (e.scrollHeight <= e.clientHeight + 10 || e.clientHeight < 100) return false; const o = getComputedStyle(e).overflowY; return /(auto|scroll|overlay)/.test(o); });
    boxes.sort((/** @type {any} */ a, /** @type {any} */ b) => b.clientHeight * b.clientWidth - a.clientHeight * a.clientWidth);
    if (boxes[0]) target = boxes[0];
  }
  const before = target.scrollTop; const h = (target === doc ? innerHeight : target.clientHeight) * 0.85;
  if (dir === 'top') target.scrollTop = 0; else if (dir === 'bottom') target.scrollTop = target.scrollHeight; else target.scrollTop += dir === 'up' ? -h : h;
  return { y: Math.round(target.scrollTop), max: Math.max(0, target.scrollHeight - target.clientHeight), moved: Math.round(target.scrollTop - before), container: target === doc ? '' : C.describe(target), n: document.getElementsByTagName('*').length };
}
/** Clicks "reject all"/"accept" in a cookie or consent banner. Returns the label clicked, or ''. */
function consentFn(/** @type {any} */ C) {
  const boxes = C.deepAll('[id*=cookie i],[class*=cookie i],[id*=consent i],[class*=consent i],[id*=gdpr i],[class*=gdpr i],[aria-label*=cookie i],[aria-label*=consent i],#onetrust-banner-sdk,#CybotCookiebotDialog,[role=dialog],[role=alertdialog],[role=region]').concat(C.fixedBoxes())
    .filter((/** @type {any} */ e) => C.visible(e) && /cookie|consent|gdpr/i.test(e.innerText || '') && (e.innerText || '').length < 4000);
  const PREFER = [/^(reject( all)?|decline( all)?|deny( all)?|refuse( all)?|only (necessary|essential)( cookies)?|(use )?(necessary|essential) (cookies )?only|continue without accepting)$/i,
    /^(accept( all)?( cookies)?|i accept|agree( and close)?|i agree|allow( all)?( cookies)?|got it|ok(ay)?|i understand|understood|close)$/i];
  for (const re of PREFER) for (const box of boxes) {
    const b = C.deepAll('button,a,[role=button],input[type=button],input[type=submit]', box).find((/** @type {any} */ x) => C.visible(x) && re.test(C.clean(x.innerText || x.value || x.getAttribute('aria-label'), 60)));
    if (b) { /** @type {any} */ (b).click(); return C.clean(/** @type {any} */ (b).innerText || /** @type {any} */ (b).value || /** @type {any} */ (b).getAttribute('aria-label'), 40); }
  }
  return '';
}
/** Closes the overlay covering point (x, y) via its close button. Returns the label clicked, or ''. */
function closeOverlayFn(/** @type {any} */ C, /** @type {number} */ x, /** @type {number} */ y) {
  let el = C.deepPoint(x, y);
  /** @type {any} */ let box = null;
  for (let n = el; n && n !== document.body; n = C.parentOf(n)) {
    const cs = getComputedStyle(n);
    if (n.matches?.('[role=dialog],[role=alertdialog],[aria-modal=true],dialog') || cs.position === 'fixed' || (cs.position === 'absolute' && Number(cs.zIndex) > 10)) box = n;
  }
  if (!box) return '';
  const CLOSE = /^(×|✕|✖|x|close|dismiss|no,? thanks|not now|maybe later|skip|cancel|continue to site|close dialog|close modal)$/i;
  const b = C.deepAll('button,a,[role=button],[aria-label],span,div', box).find((/** @type {any} */ e) => C.visible(e) && (CLOSE.test(C.clean(e.getAttribute('aria-label') || '', 40)) || CLOSE.test(C.clean(e.innerText, 40))) && C.clean(e.innerText, 40).length <= 20);
  if (b) { /** @type {any} */ (b).click(); return C.clean(/** @type {any} */ (b).getAttribute('aria-label') || /** @type {any} */ (b).innerText, 30) || 'close'; }
  return '';
}
/** Waits (in the page) until the text appears. */
async function waitTextFn(/** @type {any} */ C, /** @type {string} */ text, /** @type {number} */ ms) {
  const t = String(text).toLowerCase(); const t0 = Date.now();
  for (;;) { if (C.deepText(200000).toLowerCase().includes(t)) return { found: true, ms: Date.now() - t0 }; if (Date.now() - t0 >= ms) break; await new Promise(r => setTimeout(r, 120)); }
  return { found: false, ms: Date.now() - t0 };
}

// ---------- Reader / article extraction ----------
function articleFn() {
  const pick = () => {
    for (const sel of ['#mw-content-text .mw-parser-output', 'article [itemprop=articleBody]', '.article-body', '.post-content', '.entry-content', 'article', '[role=main]', 'main', '#content']) {
      const el = [...document.querySelectorAll(sel)].sort((a, b) => b.innerText.length - a.innerText.length)[0];
      if (el && el.innerText.length > 600) return el;
    }
    /** @type {Element} */ let best = document.body; let bestScore = 0;
    document.querySelectorAll('div,section').forEach(d => {
      const ps = d.querySelectorAll(':scope > p, :scope > div > p');
      let s = 0; ps.forEach(p => s += p.innerText.length);
      if (s > bestScore) { bestScore = s; best = d; }
    });
    return best;
  };
  const root = pick();
  const parts = [];
  root.querySelectorAll('h1,h2,h3,p,li,blockquote').forEach(n => {
    if (n.closest('nav,footer,aside,header,menu,[role=navigation],[role=menu],[aria-hidden=true],.reflist,.references,.navbox,.infobox,.mw-editsection,.interlanguage-link,.vector-menu,.mw-portlet,.toc,#toc,table,.sidebar,figure,.share,.related,.comments,.ad,[class*=newsletter]')) return;
    if (n.tagName === 'LI' && n.closest('ul,ol')?.querySelectorAll('a').length > 6 && n.innerText.length < 60) return;
    let t = n.innerText.replace(/\[\d+\]|\[citation needed\]|\[edit\]/gi, '').replace(/\s+/g, ' ').trim();
    if (t.length < 2) return;
    if (/^H[1-3]$/.test(n.tagName)) parts.push('\n## ' + t + '\n'); else if (t.length > 30 || n.tagName === 'LI') parts.push(t);
  });
  const h1 = document.querySelector('h1')?.innerText?.trim();
  return { title: h1 || document.title, url: location.href, lang: document.documentElement.lang || '', text: parts.join('\n').slice(0, 60000), byline: document.querySelector('[rel=author], .author, .byline')?.innerText?.trim()?.slice(0, 100) || '' };
}

// ---------- Visual agent overlay (cursor + glow) ----------
function overlayFn(cmd, x, y, label) {
  let root = document.getElementById('__cairn_overlay');
  if (!root) {
    root = document.createElement('div');
    root.id = '__cairn_overlay';
    root.attachShadow({ mode: 'open' }).innerHTML = `<style>
      :host{all:initial}
      .glow{position:fixed;inset:0;pointer-events:none;z-index:2147483646;border-radius:0;box-shadow:inset 0 0 0 2px rgba(130,169,217,.7),inset 0 0 36px 2px rgba(130,169,217,.22);animation:breathe 2.6s ease-in-out infinite}
      @keyframes breathe{50%{box-shadow:inset 0 0 0 2px rgba(130,169,217,.95),inset 0 0 64px 8px rgba(130,169,217,.3)}}
      .cur{position:fixed;left:0;top:0;z-index:2147483647;pointer-events:none;transition:transform .55s cubic-bezier(.22,1,.36,1);will-change:transform}
      .dot{width:18px;height:18px;border-radius:50%;background:#82A9D9;border:2px solid #fff;box-shadow:0 4px 14px rgba(0,0,0,.35);transform:translate(-50%,-50%)}
      .tag{position:absolute;left:14px;top:10px;white-space:nowrap;font:600 12px/1 system-ui,sans-serif;background:#1D1D1D;color:#EDEDEB;padding:6px 9px;border-radius:8px;box-shadow:0 6px 18px rgba(0,0,0,.3)}
      .ring{position:fixed;width:16px;height:16px;border-radius:50%;border:2px solid #82A9D9;transform:translate(-50%,-50%);pointer-events:none;z-index:2147483647;animation:ping .6s ease-out forwards}
      @keyframes ping{to{width:64px;height:64px;opacity:0}}
    </style><div class="glow"></div><div class="cur"><div class="dot"></div><div class="tag"></div></div>`;
    document.documentElement.appendChild(root);
  }
  const sh = root.shadowRoot;
  if (cmd === 'remove') { root.remove(); return; }
  if (cmd === 'move' || cmd === 'click') {
    sh.querySelector('.cur').style.transform = `translate(${x}px, ${y}px)`;
    sh.querySelector('.tag').textContent = label || '';
    if (cmd === 'click') {
      const r = document.createElement('div'); r.className = 'ring'; r.style.left = x + 'px'; r.style.top = y + 'px';
      sh.appendChild(r); setTimeout(() => r.remove(), 700);
    }
  }
}

// ---------- Login / checkout detection ----------
function pageStateFn() {
  const t = (document.body?.innerText || '').slice(0, 20000).toLowerCase();
  // Kept inside pageStateFn because it is serialised into the page. Same logic as Android assets/agent.js stockFn.
  function stockFn(t) {
    const href = location.href;
    let product = /\/(p|dp|gp\/product|gp\/aw\/d|product|products|buy|itm)\/|[?&](pid|productid|sku)=/i.test(href) ||
      /product/i.test(document.querySelector('meta[property="og:type"]')?.content || '');
    if (!product) for (const s of document.querySelectorAll('script[type="application/ld+json"]')) { if (/"@type"\s*:\s*"Product"/.test(s.textContent || '')) { product = true; break; } }
    if (/\/(s|search|q)\b|[?&](k|q|query)=/i.test(href) && !/\/(dp|p|itm)\//i.test(href)) product = false;
    if (!product) return { product: false, stock: '' };
    const enabled = (e) => e && !e.disabled && e.getAttribute('aria-disabled') !== 'true' && !/\bdisabled\b/i.test(e.className || '');
    const shown = (e) => { if (!e) return false; const r = e.getBoundingClientRect(); const cs = getComputedStyle(e); return r.width > 0 && r.height > 0 && cs.display !== 'none' && cs.visibility !== 'hidden'; };
    // 1. Store-specific buy boxes (Amazon desktop + mobile, Flipkart, Myntra, Croma, Reliance, Vijay Sales…).
    const BUY_IDS = '#add-to-cart-button, #add-to-cart-button-ubb, #buy-now-button, #mobileQuantityDropDown, input[name="submit.add-to-cart"], input[name="submit.buy-now"], #addToCart, #add-to-cart, [data-testid*="add-to-cart" i], [data-test*="add-to-cart" i], [id*="addtocart" i], [class*="add-to-cart" i], [class*="addtocart" i], [class*="AddToCart"]';
    const buyEls = [...document.querySelectorAll(BUY_IDS)].filter(e => enabled(e) && (shown(e) || shown(e.parentElement) || shown(e.closest('span,div'))));
    // 2. Buttons by label: <button>, links, ARIA buttons, Amazon's spans inside .a-button.
    const LABEL = /^(add to (cart|bag|basket|trolley)|buy now|buy with[\s\S]{0,20}|go to (cart|bag)|add to cart & checkout|pre-?order|book now)$/i;
    const labelled = [...document.querySelectorAll('button,a,input[type=submit],input[type=button],[role=button],span.a-button-text,span.a-button-inner,li')]
      .filter(e => LABEL.test(((e.innerText || e.value || e.getAttribute('aria-label') || '') + '').trim()) && enabled(e) && enabled(e.closest('button,[role=button],.a-button')) && !/a-button-disabled/.test(e.closest('.a-button')?.className || '') && shown(e));
    const live = buyEls.length > 0 || labelled.length > 0;
    // Explicit "can't buy" signals, read from the buy box or short status labels only.
    const avail = (document.querySelector('#availability, #outOfStock, #availability_feature_div, [data-testid*="availability" i], [class*="availability" i], [class*="stock-status" i]')?.innerText || '').toLowerCase();
    const STATUS = /^(out of stock|currently unavailable\.?|sold out|temporarily (out of stock|unavailable)|coming soon|notify me|this item (has been|is) discontinued|discontinued|not available|unavailable)$/i;
    const shortLabels = [...document.querySelectorAll('button,div,span,p,strong,b,h2,h3,a')].filter(e => e.childElementCount <= 2 && STATUS.test((e.innerText || '').trim()) && shown(e)).slice(0, 3).map(e => e.innerText.trim());
    const oosBox = /out of stock|currently unavailable|sold out|temporarily unavailable|discontinued|not available/.test(avail);
    const variantOos = ((t.match(/selected (colou?r|size|capacity|storage|variant|style|ram)[^\n]{0,40}\n?[^\n]{0,20}out of stock/) || [])[0] || '').replace(/\s+/g, ' ').slice(0, 80);
    // The store's own availability block wins over carousel "Add to cart" buttons of similar products.
    const stock = oosBox ? 'out' : live ? 'in' : (shortLabels.length || variantOos) ? 'out' : '';
    return { product: true, stock, variantOos: stock === 'out' ? variantOos : '', evidence: stock === 'in' ? (labelled[0]?.innerText || buyEls[0]?.value || buyEls[0]?.id || 'buy button').toString().trim().slice(0, 40) : (avail.trim().slice(0, 60) || shortLabels[0] || variantOos || '') };
  }
  return {
    hasPassword: !!document.querySelector('input[type=password]'),
    captcha: !!document.querySelector('iframe[src*="recaptcha"], iframe[src*="hcaptcha"], iframe[src*="turnstile"], #captchacharacters, [class*="captcha" i]') || /enter the characters you see|verify you are human|i'm not a robot/.test(t),
    otp: /\botp\b|one[- ]time password|verification code/.test(t) && (!!document.querySelector('input[autocomplete="one-time-code"], input[maxlength="6"], input[maxlength="4"], input[name*="otp" i], input[id*="otp" i]') || document.querySelectorAll('input[maxlength="1"]').length >= 4),
    payment: /payment method|pay ₹|pay now|upi id|card number|cvv|net banking|place (your )?order|enter upi|vpa|expiry|name on card|order summary|amount payable|total payable|भुगतान/.test(t),
    ...stockFn(t),
    paymentForm: !!document.querySelector('input[autocomplete^="cc-"], input[name*="card" i], input[name*="cvv" i], input[name*="cvc" i], input[name*="vpa" i], input[name*="upi" i], input[placeholder*="upi" i], input[placeholder*="card number" i], iframe[src*="razorpay"], iframe[src*="stripe"], iframe[src*="paytm"], iframe[src*="payu"], iframe[src*="cashfree"]'),
  };
}


// ---------- Node-side API ----------
const electron = () => require('electron');
/** @param {any} f */
const frameKey = (f) => `${f.processId}:${f.routingId}`;
/** @param {string} key */
function frameByKey(key) {
  const [p, r] = key.split(':').map(Number);
  try { const f = electron().webFrameMain.fromId(p, r); return f && !f.detached ? f : null; } catch { return null; }
}
/** @param {string} u */
const shortUrl = (u) => { try { const x = new URL(u); return x.host + x.pathname.slice(0, 40); } catch { return String(u).slice(0, 60); } };
let tagSeq = 0;
const newTag = (/** @type {string} */ p) => p + (++tagSeq).toString(36);

/** Legacy: runs fn(...args) in the main frame's isolated world (no helper library), with a deadline. */
async function run(/** @type {any} */ wc, /** @type {Function} */ fn, /** @type {any[]} */ ...args) { return driverFor(wc).evalMain(fn, args); }
/** Runs fn(C, ...args) with the helper library, in the main frame (frame=null) or a sub-frame. */
async function runC(/** @type {any} */ wc, /** @type {any} */ frame, /** @type {Function} */ fn, /** @type {any[]} */ args = [], /** @type {number} */ timeout = 12000) {
  const d = driverFor(wc);
  return frame ? d.evalFrame(frame, fn, args, { prelude: PRELUDE, timeout }) : d.evalMain(fn, args, { prelude: PRELUDE, timeout });
}

/**
 * Snapshot of the main frame plus up to 8 sub-frames (same- or cross-origin). Ids are unique across frames. Element
 * descriptors are kept on the driver so stale ids can be re-found.
 * @param {any} wc @param {number} [maxText] @param {number} [maxEls]
 */
async function snapshot(wc, maxText = 3500, maxEls = 220) {
  const d = /** @type {any} */ (driverFor(wc));
  const main = await runC(wc, null, snapshotFn, [maxText, 1, maxEls]);
  /** @type {Map<number, any>} */ const items = new Map();
  main.items.forEach((/** @type {any} */ it) => items.set(it.id, { ...it, frame: '' }));
  let next = 1 + main.lines.length; const parts = [main.lines.join('\n')]; let ftext = '';
  for (const f of d.frames()) {
    if (next > maxEls + 120) break;
    try {
      const s = await runC(wc, f, snapshotFn, [900, next, 60], 4000);
      if (!s.lines.length && s.text.length < 20) continue;
      parts.push(`--- inside frame ${shortUrl(s.url)} ---\n${s.lines.join('\n')}`);
      s.items.forEach((/** @type {any} */ it) => items.set(it.id, { ...it, frame: frameKey(f) }));
      next += s.lines.length;
      if (s.text) ftext += `\n[frame ${shortUrl(s.url)}] ${s.text}`;
    } catch (e) { parts.push(`--- frame ${shortUrl(f.url)} could not be read (${/** @type {Error} */ (e).message}) ---`); }
  }
  d.items = items; d.snapAt = Date.now();
  return { url: main.url, title: main.title, scroll: main.scroll, elements: parts.filter(Boolean).join('\n'), text: (main.text + ftext).slice(0, maxText + 2000),
    modal: main.modal, consent: main.consent, total: main.total, count: items.size };
}

/**
 * Resolves an element id from the last snapshot to { frame, id, prep }. Strategy 1: the data-cairn-id attribute.
 * Strategy 2 (stale after a re-render): re-find by tag + label + name + placeholder recorded at snapshot time.
 * @param {any} wc @param {number|string} id
 */
async function target(wc, id) {
  const d = /** @type {any} */ (driverFor(wc));
  const it = d.items?.get(Number(id));
  const frame = it?.frame ? frameByKey(it.frame) : null;
  if (it?.frame && !frame) return { error: `element ${id} was inside a frame that is gone — call read_page again` };
  const p = await runC(wc, frame, prepareFn, [String(id), 2500]);
  if (!p.error) return { frame, id: String(id), prep: p, it };
  if (it) {
    const tag = newTag('r');
    const r = await runC(wc, frame, refindFn, [it, tag]);
    if (r) { const p2 = await runC(wc, frame, prepareFn, [tag, 2500]); if (!p2.error) return { frame, id: tag, prep: p2, it, refound: true }; }
  }
  return { error: `element ${id} is no longer on the page (it changed) — call read_page and use the new ids` };
}

/** Finds an element by visible label in the main frame, then in sub-frames. @param {any} wc @param {string} text */
async function targetByText(wc, text) {
  const tag = newTag('t');
  let frame = null;
  let r = await runC(wc, null, findByTextFn, [text, tag]);
  if (!r) for (const f of driverFor(wc).frames()) { try { r = await runC(wc, f, findByTextFn, [text, tag], 4000); } catch { r = null; } if (r) { frame = f; break; } }
  if (!r) return { error: `no visible element with text "${String(text).slice(0, 60)}" — call read_page to see what is there` };
  const p = await runC(wc, frame, prepareFn, [r.id, 2500]);
  if (p.error) return { error: `the element "${r.text}" disappeared before it could be clicked` };
  return { frame, id: r.id, prep: p, text: r.text, exact: r.exact };
}

/** Page signature (main frame + sub-frame text hashes) for before/after comparison. @param {any} wc */
async function signature(wc) {
  const d = driverFor(wc);
  /** @type {any} */ let s;
  try { s = await runC(wc, null, sigFn, [], 5000); } catch (e) { s = { error: /** @type {Error} */ (e).message, url: wc.getURL() }; }
  const fr = [];
  for (const f of d.frames().slice(0, 4)) { try { const x = await runC(wc, f, sigFn, [], 2500); fr.push(`${x.th}|${x.vh}|${x.n}`); } catch { fr.push('?'); } }
  return { ...s, frames: fr.join(','), requests: d.requests, dialogs: d.dialogs.length };
}
/** Describes what changed between two signatures ('' = nothing). @param {any} a @param {any} b */
function diff(a, b) {
  if (!a || !b) return 'page changed';
  if (a.error || b.error) return b.error && /navigated/.test(b.error) ? 'page navigated' : (a.url !== b.url ? 'page navigated' : '');
  const out = [];
  if (a.url !== b.url) out.push('navigated to ' + b.url);
  else {
    if (a.th !== b.th || Math.abs(a.n - b.n) > 0) out.push('page content changed');
    if (a.vh !== b.vh) out.push('form values changed');
    if (a.open !== b.open) out.push('expanded/selected state changed');
    if (a.act !== b.act) out.push('focus moved to ' + b.act);
    if (a.frames !== b.frames) out.push('frame content changed');
    if (a.title !== b.title) out.push('title changed');
  }
  if (b.dialogs > a.dialogs) out.push('a dialog was shown');
  return out.join(', ');
}

/** Dismisses cookie/consent banners in the main frame and sub-frames. Returns the label clicked, or ''. @param {any} wc */
async function consent(wc) {
  try { const l = await runC(wc, null, consentFn, [], 4000); if (l) return l; } catch { /* page navigated */ }
  for (const f of driverFor(wc).frames()) { try { const l = await runC(wc, f, consentFn, [], 2500); if (l) return l; } catch { /* frame gone */ } }
  return '';
}
/** Waits until text is visible in the main frame or a sub-frame. @param {any} wc @param {string} text @param {number} ms */
async function waitText(wc, text, ms) {
  const t0 = Date.now();
  const once = async () => {
    try { if ((await runC(wc, null, waitTextFn, [text, 0], 3000)).found) return true; } catch { /* navigating */ }
    for (const f of driverFor(wc).frames()) { try { if ((await runC(wc, f, waitTextFn, [text, 0], 2000)).found) return true; } catch { /* frame gone */ } }
    return false;
  };
  const found = await waitFor(once, { timeout: ms, interval: 150 });
  return { found: !!found, ms: Date.now() - t0 };
}

module.exports = {
  WORLD, PRELUDE, run, runC, snapshot, target, targetByText, signature, diff, consent, waitText,
  jsClick: (/** @type {any} */ wc, /** @type {any} */ frame, /** @type {string} */ id) => runC(wc, frame, jsClickFn, [id]),
  focus: (/** @type {any} */ wc, /** @type {any} */ frame, /** @type {string} */ id, /** @type {boolean} */ clear) => runC(wc, frame, focusFn, [id, clear]),
  readValue: (/** @type {any} */ wc, /** @type {any} */ frame, /** @type {string} */ id) => runC(wc, frame, readValueFn, [id]),
  setValue: (/** @type {any} */ wc, /** @type {any} */ frame, /** @type {string} */ id, /** @type {string} */ text) => runC(wc, frame, setValueFn, [id, text]),
  submitForm: (/** @type {any} */ wc, /** @type {any} */ frame, /** @type {string} */ id) => runC(wc, frame, submitFormFn, [id]),
  select: (/** @type {any} */ wc, /** @type {any} */ frame, /** @type {string} */ id, /** @type {string} */ v) => runC(wc, frame, selectFn, [id, v]),
  prepare: (/** @type {any} */ wc, /** @type {any} */ frame, /** @type {string} */ id) => runC(wc, frame, prepareFn, [id, 2500]),
  scroll: (/** @type {any} */ wc, /** @type {string} */ dir) => runC(wc, null, scrollFn, [dir]),
  closeOverlay: (/** @type {any} */ wc, /** @type {number} */ x, /** @type {number} */ y) => runC(wc, null, closeOverlayFn, [x, y], 4000),
  article: (/** @type {any} */ wc) => run(wc, articleFn),
  overlay: (/** @type {any} */ wc, /** @type {string} */ cmd, /** @type {number} */ x = 0, /** @type {number} */ y = 0, /** @type {string} */ label = '') => run(wc, overlayFn, cmd, x, y, label).catch(() => { /* cosmetic only */ }),
  pageState: (/** @type {any} */ wc) => run(wc, pageStateFn),
  _test: { preludeFn, snapshotFn, findByTextFn, consentFn },
};
