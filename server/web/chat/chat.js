// Cairn Chat web app. Plain JS (the server CSP allows only same-origin scripts, no inline code).
(() => {
  'use strict';
  const BASE = new URL('../', document.currentScript.src).href.replace(/\/$/, '');
  const API = BASE + '/api';
  const $ = (id) => document.getElementById(id);
  const { render: md, esc, site } = window.CairnMD;
  const inCairn = /Cairn\//i.test(navigator.userAgent) || new URLSearchParams(location.search).has('from');
  const ICON = {
    copy: '<svg viewBox="0 0 24 24"><rect x="9" y="9" width="12" height="12" rx="2"/><path d="M5 15V5a2 2 0 0 1 2-2h10"/></svg>',
    check: '<svg viewBox="0 0 24 24"><path d="M20 6 9 17l-5-5"/></svg>',
    redo: '<svg viewBox="0 0 24 24"><path d="M21 12a9 9 0 1 1-3-6.7L21 8"/><path d="M21 3v5h-5"/></svg>',
    edit: '<svg viewBox="0 0 24 24"><path d="M12 20h9"/><path d="M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4Z"/></svg>',
    speak: '<svg viewBox="0 0 24 24"><path d="M11 5 6 9H2v6h4l5 4V5Z"/><path d="M15.5 8.5a5 5 0 0 1 0 7M19 5a10 10 0 0 1 0 14"/></svg>',
    dots: '<svg viewBox="0 0 24 24"><circle cx="5" cy="12" r="1.3"/><circle cx="12" cy="12" r="1.3"/><circle cx="19" cy="12" r="1.3"/></svg>',
    pin: '<svg class="pin" viewBox="0 0 24 24"><path d="M12 17v5M9 3h6l-1 7 4 3v2H6v-2l4-3Z"/></svg>',
    trash: '<svg viewBox="0 0 24 24"><path d="M3 6h18M8 6V4h8v2M6 6l1 14h10l1-14"/></svg>',
    rename: '<svg viewBox="0 0 24 24"><path d="M12 20h9"/><path d="M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4Z"/></svg>',
    x: '<svg viewBox="0 0 24 24"><path d="M18 6 6 18M6 6l12 12"/></svg>',
    file: '<svg viewBox="0 0 24 24"><path d="M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8Z"/><path d="M14 3v5h5"/></svg>',
    dl: '<svg viewBox="0 0 24 24"><path d="M12 3v12M7 10l5 5 5-5M5 21h14"/></svg>',
    globe: '<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18"/></svg>',
    code: '<svg viewBox="0 0 24 24"><path d="m8 6-6 6 6 6M16 6l6 6-6 6"/></svg>',
    chev: '<svg viewBox="0 0 24 24"><path d="m9 6 6 6-6 6"/></svg>',
    logo: '<svg viewBox="0 0 32 32"><ellipse cx="16" cy="25" rx="11" ry="4"/><ellipse cx="16" cy="16.5" rx="8" ry="3.6" opacity=".8"/><ellipse cx="16" cy="9" rx="5" ry="3" opacity=".6"/></svg>',
    sun: '<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/></svg>',
    cloud: '<svg viewBox="0 0 24 24"><path d="M17.5 19a4.5 4.5 0 1 0-1.4-8.8A6 6 0 1 0 6 17.7"/><path d="M6 19h11.5"/></svg>',
    rain: '<svg viewBox="0 0 24 24"><path d="M20 16.6A5 5 0 0 0 18 7h-1.3A8 8 0 1 0 4 15.3"/><path d="M8 19v2M8 13v2M16 19v2M16 13v2M12 21v2M12 15v2"/></svg>',
    storm: '<svg viewBox="0 0 24 24"><path d="M19 16.9A5 5 0 0 0 18 7h-1.3a8 8 0 1 0-11.6 9"/><path d="m13 11-4 6h6l-4 6"/></svg>',
    moon: '<svg viewBox="0 0 24 24"><path d="M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z"/></svg>',
    spark: '<svg viewBox="0 0 24 24"><path d="M12 3v4M12 17v4M3 12h4M17 12h4M5.6 5.6l2.8 2.8M15.6 15.6l2.8 2.8M5.6 18.4l2.8-2.8M15.6 8.4l2.8-2.8"/></svg>',
  };

  // ---------------- Auth: Cairn Account session (shared with /accounts) or a guest token ----------------
  const auth = {
    get: () => { try { return JSON.parse(localStorage.getItem('cairn.auth') || 'null'); } catch { return null; } },
    set: (v) => localStorage.setItem('cairn.auth', JSON.stringify(v)),
    clear: () => localStorage.removeItem('cairn.auth'),
  };
  let guestPromise = null;
  async function guestToken() {
    const t = localStorage.getItem('cairn.chat.guest');
    if (t) return t;
    guestPromise ??= fetch(API + '/ai/device', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ platform: 'web-chat' }) })
      .then(async r => { const j = await r.json(); if (!r.ok) throw new Error(j.error || 'Could not start a guest session'); localStorage.setItem('cairn.chat.guest', j.token); return j.token; })
      .finally(() => { guestPromise = null; });
    return guestPromise;
  }
  async function token() { const a = auth.get(); return a?.accessToken || guestToken(); }
  let refreshing = null;
  async function refresh() {
    const a = auth.get(); if (!a?.refreshToken) return false;
    refreshing ??= fetch(API + '/auth/refresh', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ refreshToken: a.refreshToken }) })
      .then(async r => { if (!r.ok) { auth.clear(); return false; } auth.set({ ...a, ...(await r.json()) }); return true; })
      .catch(() => false).finally(() => { refreshing = null; });
    return refreshing;
  }
  async function req(path, opts = {}, retried = false) {
    const headers = { Authorization: 'Bearer ' + await token(), ...(opts.body && !(opts.body instanceof FormData) ? { 'Content-Type': 'application/json' } : {}) };
    const r = await fetch(API + path, { method: opts.method || 'GET', headers, body: opts.body instanceof FormData ? opts.body : opts.body ? JSON.stringify(opts.body) : undefined, signal: opts.signal });
    if (r.status === 401 && !retried) {
      if (auth.get()) { await refresh(); if (!auth.get()) renderMe(); return req(path, opts, true); }
      localStorage.removeItem('cairn.chat.guest'); return req(path, opts, true);
    }
    return r;
  }
  async function api(path, opts) {
    const r = await req(path, opts);
    const j = await r.json().catch(() => ({}));
    if (!r.ok) throw Object.assign(new Error(j.error || 'Something went wrong'), { status: r.status });
    return j;
  }

  // ---------------- State ----------------
  const S = { threads: [], thread: null, messages: [], streaming: null, attachments: [], ctx: null, status: {}, prefs: {}, memory: [], artifacts: new Map(), art: null, region: 'IN' };
  const msgsEl = $('msgs'), scrollEl = $('scroll'), input = $('input');

  function toast(t) { const el = $('toast'); el.textContent = t; el.classList.add('show'); clearTimeout(toast.t); toast.t = setTimeout(() => el.classList.remove('show'), 2400); }
  const ago = (t) => { const d = Date.now() - t; return d < 60e3 ? 'just now' : d < 3600e3 ? Math.round(d / 60e3) + 'm ago' : d < 86400e3 ? Math.round(d / 3600e3) + 'h ago' : Math.round(d / 86400e3) + 'd ago'; };
  const blobUrl = (src) => (/^blob\//.test(src) ? `${API}/chatbot/${src}` : src);
  const fav = (u) => { const h = site(u); return h ? `https://icons.duckduckgo.com/ip3/${encodeURIComponent(h)}.ico` : ''; };
  async function copyText(t, btn) { try { await navigator.clipboard.writeText(t); if (btn) { const o = btn.innerHTML; btn.innerHTML = ICON.check; setTimeout(() => (btn.innerHTML = o), 1200); } else toast('Copied'); } catch { toast("Couldn't copy"); } }

  // ---------------- Me / account ----------------
  function renderMe() {
    const a = auth.get();
    const name = a?.user?.name || a?.user?.email?.split('@')[0] || '';
    $('meName').textContent = a ? name || 'Cairn Account' : 'Guest';
    $('meSub').textContent = a ? a.user?.email || 'Signed in' : 'Sign in to keep chats everywhere';
    $('avatar').textContent = (a ? name || 'C' : 'G').trim()[0].toUpperCase();
    const h = new Date().getHours();
    const greet = h < 5 ? 'Up late' : h < 12 ? 'Good morning' : h < 17 ? 'Good afternoon' : 'Good evening';
    const first = name.split(/\s+/)[0];
    $('hello').innerHTML = first ? `${greet}, <em>${esc(first)}</em>` : "What's on your mind?";
  }
  $('meBtn').onclick = (e) => {
    if (!auth.get()) { location.href = BASE + '/accounts/?return=' + encodeURIComponent('../chat/'); return; }
    menu(e.currentTarget, [
      { label: 'Cairn Account', icon: ICON.globe, run: () => (location.href = BASE + '/accounts/') },
      { label: 'Sign out', icon: ICON.x, danger: true, run: () => { auth.clear(); location.href = location.pathname; } },
    ], 'up');
  };
  $('themeBtn').onclick = () => {
    const dark = matchMedia('(prefers-color-scheme: dark)').matches;
    const cur = document.documentElement.dataset.theme || (dark ? 'dark' : 'light');
    const next = cur === 'dark' ? 'light' : 'dark';
    document.documentElement.dataset.theme = next; localStorage.setItem('cairn.theme', next);
  };

  // ---------------- Popup menu ----------------
  function menu(anchor, items, dir) {
    const m = $('menu');
    m.innerHTML = items.map((it, i) => `<button data-i="${i}" class="${it.danger ? 'danger' : ''}" role="menuitem">${it.icon || ''}${esc(it.label)}</button>`).join('');
    m.classList.remove('hidden');
    const r = anchor.getBoundingClientRect(); const mw = m.offsetWidth, mh = m.offsetHeight;
    m.style.left = Math.max(8, Math.min(r.left, innerWidth - mw - 8)) + 'px';
    m.style.top = (dir === 'up' ? Math.max(8, r.top - mh - 6) : Math.min(r.bottom + 6, innerHeight - mh - 8)) + 'px';
    m.onclick = (e) => { const b = e.target.closest('button'); if (!b) return; closeMenu(); items[+b.dataset.i].run(); };
    setTimeout(() => document.addEventListener('pointerdown', outside), 0);
    m.querySelector('button')?.focus();
  }
  function outside(e) { if (!e.target.closest('#menu')) closeMenu(); }
  function closeMenu() { $('menu').classList.add('hidden'); document.removeEventListener('pointerdown', outside); }

  // ---------------- Sidebar ----------------
  async function loadThreads(q = '') {
    try { S.threads = (await api('/chatbot/threads' + (q ? '?q=' + encodeURIComponent(q) : ''))).threads; } catch { S.threads = []; }
    renderThreads();
  }
  function renderThreads() {
    const el = $('threads');
    if (!S.threads.length) { el.innerHTML = `<div class="empty">${$('search').value ? 'No chats found' : 'Your chats will show up here'}</div>`; return; }
    const now = Date.now(); const day = 864e5;
    const groups = [['Pinned', t => t.pinned], ['Today', t => now - t.updatedAt < day], ['Previous 7 days', t => now - t.updatedAt < 7 * day], ['Older', () => true]];
    const seen = new Set(); let html = '';
    for (const [name, fn] of groups) {
      const list = S.threads.filter(t => !seen.has(t.id) && fn(t)); if (!list.length) continue;
      list.forEach(t => seen.add(t.id));
      html += `<h4>${name}</h4>` + list.map(t => `<a class="thread ${S.thread?.id === t.id ? 'on' : ''}" href="?c=${encodeURIComponent(t.id)}" data-id="${esc(t.id)}">${t.pinned ? ICON.pin : ''}<span>${esc(t.title)}</span><button class="more" aria-label="Chat options" data-more="${esc(t.id)}">${ICON.dots}</button></a>`).join('');
    }
    el.innerHTML = html;
  }
  $('threads').addEventListener('click', (e) => {
    const more = e.target.closest('[data-more]');
    const a = e.target.closest('.thread');
    if (!a) return;
    e.preventDefault();
    if (more) {
      const t = S.threads.find(x => x.id === more.dataset.more);
      return menu(more, [
        { label: 'Rename', icon: ICON.rename, run: () => renameThread(t) },
        { label: t.pinned ? 'Unpin' : 'Pin', icon: ICON.pin, run: async () => { await api(`/chatbot/threads/${t.id}`, { method: 'PATCH', body: { pinned: !t.pinned } }); loadThreads(); } },
        { label: 'Delete', icon: ICON.trash, danger: true, run: () => deleteThread(t) },
      ]);
    }
    openThread(a.dataset.id); closeSide();
  });
  function renameThread(t) {
    const a = $('threads').querySelector(`[data-id="${CSS.escape(t.id)}"] span`); if (!a) return;
    const inp = document.createElement('input'); inp.value = t.title; inp.className = 'rename';
    inp.style.cssText = 'flex:1;min-width:0;background:var(--bg);border:1px solid var(--accent);border-radius:6px;padding:2px 6px;outline:none;font-size:14px';
    a.replaceWith(inp); inp.focus(); inp.select();
    const done = async (save) => {
      inp.onblur = null;
      const v = inp.value.trim();
      if (save && v && v !== t.title) { await api(`/chatbot/threads/${t.id}`, { method: 'PATCH', body: { title: v } }).catch(() => {}); if (S.thread?.id === t.id) $('barTitle').textContent = v; }
      loadThreads($('search').value.trim());
    };
    inp.onkeydown = (e) => { e.stopPropagation(); if (e.key === 'Enter') done(true); if (e.key === 'Escape') done(false); };
    inp.onclick = (e) => { e.preventDefault(); e.stopPropagation(); };
    inp.onblur = () => done(true);
  }
  async function deleteThread(t) {
    if (!confirm(`Delete "${t.title}"?`)) return;
    await api(`/chatbot/threads/${t.id}`, { method: 'DELETE' }).catch(() => {});
    if (S.thread?.id === t.id) newChat();
    loadThreads(); toast('Chat deleted');
  }
  let searchT;
  $('search').oninput = () => { clearTimeout(searchT); searchT = setTimeout(() => loadThreads($('search').value.trim()), 220); };
  const openSide = () => $('app').classList.add('side-open');
  const closeSide = () => $('app').classList.remove('side-open');
  $('sideOpen').onclick = openSide; $('sideClose').onclick = closeSide; $('scrim').onclick = closeSide;

  // ---------------- Home screen ----------------
  const SUGGEST = [
    { i: ICON.globe, t: "Today's top news", s: 'Live headlines, summarised', p: "What are today's top news stories in India? Keep it short." },
    { i: ICON.sun, t: 'Weather this week', s: 'Forecast for your city', p: 'What is the weather this week in ' },
    { i: ICON.code, t: 'Build a mini app', s: 'Runs right here in the chat', p: 'Build an interactive expense tracker app with a chart, dark theme.' },
    { i: ICON.spark, t: 'Show photos', s: 'Beautiful real pictures', p: 'Show me beautiful photos of Ladakh' },
    { i: ICON.file, t: 'Make a document', s: 'Word, PDF, Excel or slides', p: 'Make a one-page PDF study plan for JEE Physics for the next 30 days.' },
    { i: ICON.spark, t: 'Markets right now', s: 'Nifty, Sensex, stocks, crypto', p: 'How are Nifty 50 and Sensex doing today?' },
  ];
  function renderHome() {
    $('suggest').innerHTML = SUGGEST.map((x, k) => `<button class="sg" data-k="${k}">${x.i}<span><b>${esc(x.t)}</b><small>${esc(x.s)}</small></span></button>`).join('');
  }
  $('suggest').onclick = (e) => {
    const b = e.target.closest('.sg'); if (!b) return;
    const s = SUGGEST[+b.dataset.k];
    if (s.p.endsWith(' ')) { input.value = s.p; autosize(); input.focus(); } else send(s.p);
  };
  async function loadLive(region = S.region) {
    S.region = region;
    $('regions').querySelectorAll('button').forEach(b => b.classList.toggle('on', b.dataset.r === region));
    const grid = $('liveGrid');
    try {
      const r = await fetch(`${API}/chatbot/live?region=${region}`); const { items } = await r.json();
      if (!items?.length) throw 0;
      grid.innerHTML = items.slice(0, 8).map((n, k) => `<button class="news" data-k="${k}"><b>${esc(n.title)}</b><small><span class="tag">${esc(n.topic === 'top' ? 'Top' : n.topic)}</span>· ${esc(n.source || site(n.url))}${n.published ? ' · ' + ago(Date.parse(n.published)) : ''}</small></button>`).join('');
      grid.onclick = (e) => { const b = e.target.closest('.news'); if (b) send(`Tell me more about this news: "${items[+b.dataset.k].title}"`); };
    } catch { grid.innerHTML = '<div class="news"><b>Live news is unavailable right now</b><small>Ask about anything and Cairn will search the web.</small></div>'; }
  }
  $('regions').onclick = (e) => { const b = e.target.closest('button'); if (b) loadLive(b.dataset.r); };
  function showHome(on) { $('home').classList.toggle('hidden', !on); msgsEl.classList.toggle('hidden', on); }

  // ---------------- Threads ----------------
  function newChat() {
    detachStream();
    S.thread = null; S.messages = []; S.artifacts.clear(); closeArtifact();
    msgsEl.innerHTML = ''; showHome(true); $('barTitle').textContent = 'New chat';
    history.replaceState(null, '', location.pathname);
    renderThreads(); input.focus();
  }
  $('newChat').onclick = () => { newChat(); closeSide(); };
  $('newChat2').onclick = () => newChat();
  async function openThread(id, push = true) {
    detachStream(); // switching chats doesn't stop an answer: it keeps going on the server

    try {
      const j = await api(`/chatbot/threads/${encodeURIComponent(id)}`);
      S.thread = j.thread; S.messages = j.messages; S.artifacts.clear(); closeArtifact();
      $('barTitle').textContent = j.thread.title;
      if (push) history.pushState(null, '', '?c=' + encodeURIComponent(id));
      showHome(false); msgsEl.innerHTML = '';
      for (const m of j.messages) msgsEl.append(m.role === 'user' ? userEl(m) : botEl(m).el);
      markLast(); renderThreads();
      requestAnimationFrame(() => (scrollEl.scrollTop = scrollEl.scrollHeight));
      // An answer still being written (sent from another device, or before a reload): pick it up live.
      const live = await api(`/chatbot/threads/${encodeURIComponent(id)}/live?status=1`).catch(() => null);
      if (live?.live && S.thread?.id === id && !S.streaming) {
        const bot = botEl({ content: '', meta: {} });
        bot.state.streaming = true; bot.paint(); msgsEl.append(bot.el); markLast(); pinned = true; toBottom();
        follow(bot, id, null, (signal) => req(`/chatbot/threads/${encodeURIComponent(id)}/live?from=0`, { signal }));
      }
    } catch (e) { toast(e.status === 404 ? 'That chat is gone' : e.message); newChat(); }
  }
  addEventListener('popstate', () => { const c = new URLSearchParams(location.search).get('c'); c ? openThread(c, false) : newChat(); });

  // ---------------- Message rendering ----------------
  function userEl(m) {
    const el = document.createElement('div'); el.className = 'm user'; el.dataset.id = m.id || '';
    const meta = m.meta || {};
    let html = '';
    if (meta.page?.url) html += `<div class="page-ref">${ICON.globe}<span>${esc(meta.page.title || meta.page.url)}</span></div>`;
    const atts = meta.attachments || [];
    if (atts.length) html += '<div class="atts">' + atts.map(a => (a.kind === 'image' ? `<img src="${esc(a.src || blobUrl('blob/' + a.id))}" alt="${esc(a.name || 'image')}">` : `<span class="att-file">${ICON.file}${esc(a.name)}</span>`)).join('') + '</div>';
    html += `<div class="bubble">${esc(m.content)}</div><div class="m-actions"><button data-act="copy" aria-label="Copy" title="Copy">${ICON.copy}</button><button data-act="edit" aria-label="Edit" title="Edit and resend">${ICON.edit}</button></div>`;
    el.innerHTML = html; el._m = m;
    return el;
  }
  // The newest characters of a streaming answer are drawn with falling opacity, so words seem to ink in softly
  // (ChatGPT-style) instead of popping in.
  function fadeTail(root, n = 40) {
    const w = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, { acceptNode: (t) => (t.nodeValue.trim() && !t.parentElement.closest('.iui,pre,.katex,.thinking') ? NodeFilter.FILTER_ACCEPT : NodeFilter.FILTER_REJECT) });
    const nodes = []; for (let t; (t = w.nextNode());) nodes.push(t);
    let left = n;
    for (let i = nodes.length - 1; i >= 0 && left > 0; i--) {
      const t = nodes[i], v = t.nodeValue, take = Math.min(left, v.length), start = v.length - take;
      const frag = document.createDocumentFragment();
      if (start) frag.append(v.slice(0, start));
      for (let k = start; k < v.length; k += 3) { const sp = document.createElement('span'); sp.className = 'ink'; sp.textContent = v.slice(k, k + 3); frag.append(sp); }
      t.replaceWith(frag); left -= take;
    }
    const inks = root.querySelectorAll('span.ink'), L = inks.length;
    inks.forEach((sp, i) => { sp.style.opacity = (1 - 0.85 * ((i + 1) / L) ** 1.6).toFixed(2); });
  }
  // Builds (or rebuilds) one assistant message. Returns { el, update(meta, text, streaming) }.
  function botEl(m) {
    const el = document.createElement('div'); el.className = 'm bot'; el.dataset.id = m.id || '';
    el.innerHTML = `<div class="who">${ICON.logo}Cairn</div><div class="steps"></div><div class="pages"></div><div class="src-row"></div><div class="cards"></div><div class="imgs"></div><div class="arts"></div><div class="files"></div><div class="md"></div><div class="err"></div><div class="m-actions"></div><div class="sugg"></div>`;
    el._m = m;
    const q = (c) => el.querySelector('.' + c);
    const state = { text: m.content || '', meta: m.meta || {}, streaming: false };
    function paint() {
      const meta = state.meta;
      const steps = meta.liveSteps || (meta.steps || []).map(s => ({ ...s, state: 'done' }));
      q('steps').innerHTML = steps.map(s => `<div class="step ${s.state}"><span class="dot"></span>${esc(s.label || s.name)}${s.error ? ' · ' + esc(s.error) : ''}</div>`).join('');
      q('steps').style.display = steps.length ? '' : 'none';
      // Gemini-style live page card: what Cairn is looking at right now on the site.
      const pg = (meta.pages || []).at(-1);
      if (pg) {
        const act = { click: pg.target ? `Clicked “${pg.target}”` : 'Followed a link', search: `Searched “${pg.target}”`, back: 'Went back' }[pg.action] || 'Opened';
        const shot = pg.shot ? (/^blob\//.test(pg.shot) ? blobUrl(pg.shot) : pg.shot) : '';
        const live = state.streaming && !state.text;
        q('pages').innerHTML = `<a class="page-live" href="${esc(pg.url)}" target="_blank" rel="noopener noreferrer"><div class="shot">${shot ? `<img src="${esc(shot)}" alt="" loading="lazy" referrerpolicy="no-referrer">` : ''}<span class="tag ${live ? 'on' : ''}">${live ? 'Live' : 'Visited'}</span></div><div class="cap"><img src="${esc(fav(pg.url))}" alt=""><span><b>${esc(pg.title || site(pg.url))}</b><small>${esc(act)} · ${esc(site(pg.url))}</small></span></div></a>`;
      }
      q('pages').style.display = pg ? '' : 'none';
      const src = meta.sources || [];
      q('src-row').innerHTML = src.map(s => `<a class="src" href="${esc(s.url)}" target="_blank" rel="noopener noreferrer" title="${esc(s.title)}"><b>${esc(s.title || s.url)}</b><small><img src="${esc(fav(s.url))}" alt="" loading="lazy" referrerpolicy="no-referrer">${esc(s.site || site(s.url))}<em>${s.n}</em></small></a>`).join('');
      q('src-row').style.display = src.length ? '' : 'none';
      q('cards').innerHTML = (meta.cards || []).map(cardHtml).join('');
      q('cards').style.display = (meta.cards || []).length ? '' : 'none';
      paintImages(meta.images || []);
      q('arts').innerHTML = (meta.artifacts || []).map(a => `<button class="art-card" data-art="${esc(a.id)}" data-v="${a.version}"><span class="fc-ico art">${ICON.code}</span><span class="fc-txt"><b>${esc(a.title)}</b><small>${esc(artKind(a))}${a.version > 1 ? ' · v' + a.version : ''} · Click to open</small></span><span class="fc-go">${ICON.chev}</span></button>`).join('');
      q('files').innerHTML = (meta.files || []).map(f => {
        const ready = !!el.dataset.id;
        const href = ready ? `${API}/chatbot/file/${encodeURIComponent(el.dataset.id)}/${encodeURIComponent(f.id)}` : '';
        return `<a class="file-card" ${ready ? `href="${esc(href)}" download` : 'aria-disabled="true"'}><span class="fc-ico ${esc(f.format)}">${esc(f.format === 'code' ? (f.name.split('.').pop() || 'code').slice(0, 4) : f.format)}</span><span class="fc-txt"><b>${esc(f.name)}</b><small>${esc(f.label || f.format)} · ${ready ? 'Download' : 'Preparing…'}</small></span><span class="fc-go">${ICON.dl}</span></a>`;
      }).join('');
      const body = state.text.replace(/<think>[\s\S]*?(<\/think>|$)/g, '');
      q('md').innerHTML = body ? md(body, { sources: src, streaming: state.streaming }) : (state.streaming && !steps.some(s => s.state === 'run') ? '<div class="thinking"><i></i><i></i><i></i></div>' : '');
      if (window.CairnUI) CairnUI.hydrate(q('md'), state.streaming);
      if (state.streaming && body) fadeTail(q('md'));
      q('md').classList.toggle('cursor', state.streaming && !!body);
      q('err').innerHTML = meta.error ? `<div class="err-box">${esc(meta.error)}<button data-act="retry">Try again</button></div>` : '';
      q('m-actions').innerHTML = state.streaming || !el.dataset.id ? '' : `<button data-act="copy" aria-label="Copy" title="Copy">${ICON.copy}</button><button data-act="regen" aria-label="Regenerate" title="Regenerate">${ICON.redo}</button><button data-act="speak" aria-label="Read aloud" title="Read aloud">${ICON.speak}</button>${meta.stopped ? '<small style="color:var(--faint);font-size:12px;align-self:center;margin-left:6px">Stopped</small>' : ''}`;
      const sg = state.streaming || !el.dataset.id || el !== el.parentElement?.lastElementChild ? [] : (meta.suggestions || []);
      q('sugg').innerHTML = sg.map(x => `<button data-sugg="${esc(x)}">${esc(x)}</button>`).join('');
      q('sugg').style.display = sg.length ? '' : 'none';
      q('sugg').querySelectorAll('[data-sugg]').forEach(b => { b.onclick = () => { q('sugg').innerHTML = ''; send(b.dataset.sugg); }; });
    }
    function paintImages(imgs) {
      const box = q('imgs');
      if (!imgs.length) { box.innerHTML = ''; box.style.display = 'none'; return; }
      box.style.display = '';
      const have = new Set([...box.children].map(c => c.dataset.id));
      for (const im of imgs) {
        if (have.has(im.id)) continue;
        const d = document.createElement('div'); d.className = 'gimg loading'; d.dataset.id = im.id;
        if (im.width && im.height) d.style.aspectRatio = `${im.width}/${im.height}`;
        const src = blobUrl(im.src);
        d.innerHTML = `<img alt="${esc(im.prompt || 'Generated image')}" referrerpolicy="no-referrer">${im.found && im.credit ? `<a class="img-credit" href="${esc(im.link || src)}" target="_blank" rel="noopener noreferrer">${esc(im.credit)}</a>` : ''}<div class="img-acts"><button data-act="retry-img" title="Retry" aria-label="Retry">${ICON.redo}</button><a href="${esc(src)}" target="_blank" rel="noopener noreferrer" download="cairn-image.png" title="Open" aria-label="Open">${ICON.dl}</a></div>`;
        const img = d.querySelector('img');
        img.onload = () => d.classList.remove('loading', 'failed');
        img.onerror = () => { d.classList.remove('loading'); d.classList.add('failed'); };
        const load = () => { d.classList.remove('failed'); d.classList.add('loading'); if (im.external && !im.found) loadExternal(src, img, d); else img.src = src; };
        load();
        d.querySelector('[data-act=retry-img]').onclick = (e) => { e.stopPropagation(); load(); };
        img.onclick = () => lightbox(img.src);
        box.append(d);
      }
    }
    (state.meta.artifacts || []).forEach(addArtifact);
    paint();
    return { el, state, paint };
  }
  // Keyless images come straight from Pollinations to the user's browser (free tier: about 1 image per 45 s per
  // network). Fetch first so a "free limit" reply waits and retries instead of showing their placeholder picture.
  async function loadExternal(src, img, box) {
    for (let i = 0; i < 6; i++) {
      try {
        const r = await fetch(src, { mode: 'cors', credentials: 'omit', referrerPolicy: 'no-referrer' });
        if (r.ok && /^image\//.test(r.headers.get('content-type') || '')) { img.src = URL.createObjectURL(await r.blob()); return; }
        if (r.status === 403 || r.status === 401) break; // a browser check is needed: let <img> load it directly
        const j = await r.json().catch(() => ({}));
        const wait = Math.min(50, Math.max(3, +(String(j.error?.message || '').match(/retry after (\d+)\s*s/i)?.[1] || 0) + 1 || 8));
        box.dataset.wait = 'Queued, ready in about ' + wait + 's';
        await new Promise(res => setTimeout(res, wait * 1000));
      } catch { await new Promise(res => setTimeout(res, 4000)); }
    }
    img.src = src; // last resort: let the browser try directly
  }
  const artKind = (a) => ({ html: 'Web page', react: 'React app', svg: 'SVG graphic', mermaid: 'Diagram', markdown: 'Document', code: (a.language || 'Code').replace(/^./, c => c.toUpperCase()) }[a.type] || 'Artifact');

  function wxIcon(sky) { return /thunder/i.test(sky) ? ICON.storm : /rain|drizzle|shower/i.test(sky) ? ICON.rain : /cloud|overcast|fog/i.test(sky) ? ICON.cloud : ICON.sun; }
  const num = (v, d = 2) => (v == null || isNaN(v) ? '–' : Number(v).toLocaleString('en-IN', { maximumFractionDigits: d }));
  function cardHtml(c) {
    if (c.kind === 'weather') {
      const n = c.now || {};
      const days = (c.days || []).slice(0, 4).map((d, i) => `<div class="wx-day">${i === 0 ? 'Today' : new Date(d.date + 'T12:00').toLocaleDateString('en-IN', { weekday: 'short' })}<b>${Math.round(d.maxC)}° / ${Math.round(d.minC)}°</b>${d.rainChance != null ? d.rainChance + '% rain' : esc(d.sky)}</div>`).join('');
      return `<div class="wx"><div class="wx-top"><div class="wx-ico">${n.day === false && /clear/i.test(n.sky) ? ICON.moon : wxIcon(n.sky || '')}</div><div><div class="wx-t">${Math.round(n.tempC)}<small>°C</small></div></div><div><div class="wx-place">${esc(c.place)}</div><div class="wx-sub">${esc(n.sky || '')} · Feels ${Math.round(n.feelsC)}° · Humidity ${n.humidity}% · Wind ${Math.round(n.windKmh)} km/h</div></div></div>${days ? `<div class="wx-days">${days}</div>` : ''}</div>`;
    }
    if (c.kind === 'crypto') {
      const ch = c.change24hPct;
      return `<div class="mk"><div class="mk-top"><span><span class="mk-name">${esc(c.name)}</span> <span class="mk-sym">${esc(String(c.symbol || '').toUpperCase())} · CoinGecko</span></span></div><div class="mk-price">₹${num(c.priceInr)}<span class="mk-chg ${ch >= 0 ? 'up' : 'down'}">${ch != null ? (ch >= 0 ? '+' : '') + ch + '% 24h' : ''}</span></div><div class="mk-meta"><span>$${num(c.priceUsd)}</span>${c.updated ? `<span>Updated ${ago(Date.parse(c.updated))}</span>` : ''}</div></div>`;
    }
    if (c.kind === 'market') {
      const ch = c.changePct; const cur = c.currency === 'INR' ? '₹' : c.currency === 'USD' ? '$' : (c.currency ? c.currency + ' ' : '');
      const pts = (c.last5Closes || []).filter(x => x != null);
      let spark = '';
      if (pts.length > 1) {
        const lo = Math.min(...pts), hi = Math.max(...pts), w = 300, h = 46;
        const d = pts.map((p, i) => `${(i / (pts.length - 1)) * w},${hi === lo ? h / 2 : h - 4 - ((p - lo) / (hi - lo)) * (h - 8)}`).join(' ');
        spark = `<svg class="spark ${ch >= 0 ? 'up' : 'down'}" viewBox="0 0 ${w} ${h}" preserveAspectRatio="none"><polyline points="${d}" stroke="currentColor" fill="none" vector-effect="non-scaling-stroke"/></svg>`;
      }
      return `<div class="mk"><div class="mk-top"><span><span class="mk-name">${esc(c.name)}</span> <span class="mk-sym">${esc(c.symbol)}${c.exchange ? ' · ' + esc(c.exchange) : ''}</span></span></div><div class="mk-price">${cur}${num(c.price)}<span class="mk-chg ${ch >= 0 ? 'up' : 'down'}">${ch != null ? (ch >= 0 ? '+' : '') + ch + '%' : ''}</span></div>${spark}<div class="mk-meta">${c.dayLow != null ? `<span>Day ${num(c.dayLow)} – ${num(c.dayHigh)}</span>` : ''}${c.previousClose != null ? `<span>Prev close ${num(c.previousClose)}</span>` : ''}${c.updated ? `<span>${ago(Date.parse(c.updated))}</span>` : ''}</div></div>`;
    }
    return '';
  }
  function lightbox(src) {
    const d = document.createElement('div'); d.className = 'lightbox'; d.innerHTML = `<img src="${esc(src)}" alt="">`;
    d.onclick = () => d.remove(); document.addEventListener('keydown', function k(e) { if (e.key === 'Escape') { d.remove(); document.removeEventListener('keydown', k); } });
    document.body.append(d);
  }
  function markLast() { msgsEl.querySelectorAll('.m.last').forEach(x => x.classList.remove('last')); msgsEl.lastElementChild?.classList.add('last'); }

  // Message actions (copy, edit, regenerate, read aloud, retry, open artifact, copy code)
  msgsEl.addEventListener('click', (e) => {
    const cc = e.target.closest('.copy-code');
    if (cc) { const code = cc.closest('.code').querySelector('code').innerText; copyText(code).then(() => { cc.textContent = 'Copied'; setTimeout(() => (cc.textContent = 'Copy'), 1200); }); return; }
    const art = e.target.closest('[data-art]');
    if (art) return openArtifact(art.dataset.art, +art.dataset.v);
    const b = e.target.closest('[data-act]'); if (!b) return;
    const mEl = b.closest('.m'); const m = mEl?._m;
    const act = b.dataset.act;
    if (act === 'copy') return copyText(mEl.classList.contains('user') ? m.content : (mEl.querySelector('.md').innerText || ''), b);
    if (act === 'speak') return speak(mEl.querySelector('.md').innerText, b);
    if (act === 'regen' && mEl.dataset.id) { removeFrom(mEl); return send(null, { regenerate: mEl.dataset.id }); }
    if (act === 'retry') {
      const prev = mEl.previousElementSibling;
      mEl.remove();
      if (prev?.classList.contains('user') && prev.dataset.id) { removeFrom(prev); return send(prev._m.content, { editFrom: prev.dataset.id, attachments: prev._m.meta?.attachments }); }
      if (prev?.classList.contains('user')) { const t = prev._m.content; prev.remove(); return send(t); }
    }
    if (act === 'edit' && mEl.dataset.id) return editUser(mEl);
  });
  function removeFrom(el) { while (el.nextElementSibling) el.nextElementSibling.remove(); el.remove(); }
  function editUser(mEl) {
    if (S.streaming) return;
    const m = mEl._m; const bubble = mEl.querySelector('.bubble');
    const box = document.createElement('div'); box.className = 'edit-box';
    box.innerHTML = `<textarea>${esc(m.content)}</textarea><div><button class="btn ghost" data-x>Cancel</button><button class="btn primary" data-ok>Send</button></div>`;
    bubble.replaceWith(box); mEl.querySelector('.m-actions').style.display = 'none';
    const ta = box.querySelector('textarea'); ta.focus(); ta.setSelectionRange(ta.value.length, ta.value.length);
    box.querySelector('[data-x]').onclick = () => { box.replaceWith(bubble); mEl.querySelector('.m-actions').style.display = ''; };
    const go = () => { const v = ta.value.trim(); if (!v) return; const id = mEl.dataset.id; const atts = m.meta?.attachments; removeFrom(mEl); send(v, { editFrom: id, attachments: atts }); };
    box.querySelector('[data-ok]').onclick = go;
    ta.onkeydown = (e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); go(); } };
  }
  function speak(text, btn) {
    if (!('speechSynthesis' in window)) return toast('Read aloud is not supported here');
    if (speechSynthesis.speaking) { speechSynthesis.cancel(); return; }
    const u = new SpeechSynthesisUtterance(text.slice(0, 6000));
    u.lang = /[\u0900-\u097F]/.test(text) ? 'hi-IN' : 'en-IN';
    btn.classList.add('on'); u.onend = () => btn.classList.remove('on');
    speechSynthesis.speak(u);
  }

  // ---------------- Sending and streaming ----------------
  let pinned = true; // auto-scroll while the user is at the bottom
  const barEl = document.querySelector('.bar');
  const downBtn = document.createElement('button');
  downBtn.type = 'button'; downBtn.className = 'to-bottom'; downBtn.setAttribute('aria-label', 'Scroll to bottom');
  downBtn.innerHTML = '<svg viewBox="0 0 24 24"><path d="M12 5v14M5 12l7 7 7-7"/></svg>';
  downBtn.onclick = () => { pinned = true; scrollEl.scrollTo({ top: scrollEl.scrollHeight, behavior: 'smooth' }); };
  document.querySelector('.composer-wrap')?.append(downBtn);
  scrollEl.addEventListener('scroll', () => {
    const gap = scrollEl.scrollHeight - scrollEl.scrollTop - scrollEl.clientHeight;
    pinned = gap < 80;
    barEl?.classList.toggle('scrolled', scrollEl.scrollTop > 4);
    downBtn.classList.toggle('show', gap > 240 && !msgsEl.classList.contains('hidden'));
  }, { passive: true });
  const toBottom = () => { if (pinned) scrollEl.scrollTop = scrollEl.scrollHeight; };

  if (window.CairnUI) CairnUI.send = (t) => send(t);
  async function send(text, opts = {}) {
    document.querySelectorAll('.m.bot .sugg').forEach(x => { x.innerHTML = ''; x.style.display = 'none'; });
    if (S.streaming) return;
    text = text == null ? null : String(text).trim();
    const ready = S.attachments.filter(a => !a.busy);
    if (S.attachments.some(a => a.busy)) return toast('Wait for the files to finish uploading');
    if (!opts.regenerate && !text && !ready.length) return;
    try {
      if (!S.thread) {
        const j = await api('/chatbot/threads', { method: 'POST' });
        S.thread = j.thread; history.replaceState(null, '', '?c=' + encodeURIComponent(j.thread.id));
        S.threads.unshift({ id: j.thread.id, title: j.thread.title || 'New chat', pinned: false, updatedAt: Date.now() }); renderThreads();
      }
    } catch (e) { return toast(e.message); }
    showHome(false);
    const atts = opts.attachments || ready.map(a => (a.kind === 'image' ? { kind: 'image', id: a.id, name: a.name, src: a.src } : { kind: 'text', name: a.name, text: a.text, note: a.note, fileKind: a.fileKind, size: a.size }));
    let uEl = null;
    if (!opts.regenerate) {
      uEl = userEl({ content: text || '', meta: { attachments: atts, page: S.ctx ? { title: S.ctx.title, url: S.ctx.url } : undefined } });
      msgsEl.append(uEl);
    }
    const bot = botEl({ content: '', meta: {} });
    bot.state.streaming = true; bot.paint();
    msgsEl.append(bot.el); markLast(); pinned = true; toBottom();
    input.value = ''; autosize(); S.attachments = []; renderAttachments();
    const ctxId = S.ctx?.id; clearCtx();

    askNotify();
    const body = {
      text, attachments: atts.map(a => (a.kind === 'image' ? { kind: 'image', id: a.id } : a)),
      regenerate: opts.regenerate, editFrom: opts.editFrom, contextId: ctxId, detach: true,
      client: { tz: Intl.DateTimeFormat().resolvedOptions().timeZone, country: (navigator.language.split('-')[1] || 'IN').toUpperCase(), inCairn },
    };
    await follow(bot, S.thread.id, uEl, (signal) => req(`/chatbot/threads/${encodeURIComponent(S.thread.id)}/messages`, { method: 'POST', body, signal }));
  }

  // Follows one answer. The server keeps writing even if this tab sleeps, the phone locks or Wi-Fi drops: when the
  // stream breaks we re-attach from the last event we saw (GET /live?from=n), so nothing is lost or repeated.
  async function follow(bot, threadId, uEl, open) {
    const ctl = new AbortController(); S.streaming = ctl; S.streamThread = threadId; setBusy(true);
    const meta = bot.state.meta; meta.liveSteps = meta.liveSteps || [];
    const pace = pacer(bot, () => toBottom());
    let seen = 0, finished = false, tries = 0;
    const onEvent = (ev) => {
      seen++;
      switch (ev.t) {
        case 'start': if (uEl && ev.userMessageId) { uEl.dataset.id = ev.userMessageId; uEl._m.id = ev.userMessageId; } break;
        case 'text': pace.push(ev.d); break;
        case 'replace': pace.replace(ev.text || ''); break;
        case 'tool': {
          const st = meta.liveSteps.find(x => x.id === ev.id);
          if (st) { st.state = ev.state; if (ev.error) st.error = ev.error; } else meta.liveSteps.push({ id: ev.id, name: ev.name, label: ev.label, state: ev.state });
          pace.paint(); break;
        }
        case 'page': (meta.pages ||= []).push(ev.page); pace.paint(); break;
        case 'sources': (meta.sources ||= []).push(...ev.items); pace.paint(); break;
        case 'card': (meta.cards ||= []).push(ev.card); pace.paint(); break;
        case 'image': (meta.images ||= []).push(ev.image); pace.paint(); break;
        case 'file': (meta.files ||= []).push(ev.file); pace.paint(); break;
        case 'files': bot.el.dataset.id = ev.messageId; meta.files = ev.files; pace.paint(); break;
        case 'artifact': (meta.artifacts ||= []).push(ev.artifact); addArtifact(ev.artifact); if (S.thread?.id === threadId) openArtifact(ev.artifact.id, ev.artifact.version, { auto: true }); pace.paint(); break;
        case 'memory': toast('Saved to memory: ' + ev.memory.fact); break;
        case 'suggestions': meta.suggestions = ev.items || []; pace.paint(); break;
        case 'title': if (S.thread?.id === threadId) { S.thread.title = ev.title; $('barTitle').textContent = ev.title; } break;
        case 'error': meta.error = ev.message; pace.paint(); break;
        case 'done': finished = true; if (ev.stopped) meta.stopped = true; if (ev.messageId) { bot.el.dataset.id = ev.messageId; bot.el._m.id = ev.messageId; } break;
      }
    };
    try {
      for (;;) {
        try {
          const r = await open(ctl.signal);
          if (r.status === 404 && seen) break; // the answer finished long ago: the reload below shows it
          if (!r.ok || !/event-stream/.test(r.headers.get('content-type') || '')) {
            const j = await r.json().catch(() => ({}));
            throw Object.assign(new Error(j.error || `Cairn couldn't answer (${r.status})`), { status: r.status, fatal: true });
          }
          await readSSE(r, onEvent);
          if (finished) break;
        } catch (e) {
          if (e.name === 'AbortError' || ctl.signal.aborted) { meta.stopped = true; break; }
          if (e.fatal || ++tries > 6) { meta.error = e.status === 429 ? e.message : e.message || 'Network error. Check your connection.'; break; }
        }
        // Connection dropped mid-answer: wait a moment (longer while the tab is hidden), then re-attach.
        await new Promise(r => setTimeout(r, document.hidden ? 4000 : Math.min(800 * tries + 300, 4000)));
        if (ctl.signal.aborted) { meta.stopped = true; break; }
        open = (signal) => req(`/chatbot/threads/${encodeURIComponent(threadId)}/live?from=${seen}`, { signal });
      }
      await pace.finish();
    } finally {
      if (S.streaming === ctl) { S.streaming = null; S.streamThread = null; setBusy(false); }
      bot.state.streaming = false; meta.steps = (meta.liveSteps || []).filter(s => s.state !== 'error'); delete meta.liveSteps;
      bot.paint(); markLast(); toBottom();
      loadThreads($('search').value.trim());
      if (finished && document.hidden && !meta.error) notifyDone(threadId, bot.state.text);
      if (!finished && !meta.stopped && !meta.error && S.thread?.id === threadId) openThread(threadId, false);
    }
  }

  async function readSSE(r, onEvent) {
    const reader = r.body.getReader(); const dec = new TextDecoder(); let buf = '';
    for (;;) {
      const { value, done } = await reader.read(); if (done) break;
      buf += dec.decode(value, { stream: true });
      let i;
      while ((i = buf.indexOf('\n\n')) >= 0) {
        const chunk = buf.slice(0, i); buf = buf.slice(i + 2);
        for (const line of chunk.split('\n')) {
          if (!line.startsWith('data: ')) continue;
          let ev; try { ev = JSON.parse(line.slice(6)); } catch { continue; }
          onEvent(ev);
        }
      }
    }
  }

  // Smooth typing: text from the network goes into a buffer and is revealed word by word at an adaptive pace (faster
  // when far behind, never more than ~0.6 s behind), with the newest words fading in, instead of jumping in chunks.
  function pacer(bot, after) {
    let target = bot.state.text, raf = 0, last = 0, done = null;
    const reduce = matchMedia('(prefers-reduced-motion: reduce)').matches;
    const tick = (t) => {
      raf = 0;
      const shown = bot.state.text.length;
      const dt = last ? Math.min(64, t - last) : 16; last = t;
      if (shown < target.length) {
        const backlog = target.length - shown;
        let n = reduce || document.hidden ? backlog : Math.max(1, Math.ceil(backlog * dt / 380), Math.round(dt * 0.07));
        let end = Math.min(target.length, shown + n);
        const sp = target.slice(end, end + 12).search(/[\s,.!?;:)\]]/); // finish the word
        if (sp >= 0 && end < target.length) end += sp;
        bot.state.text = target.slice(0, end);
        bot.paint(); after();
      }
      if (bot.state.text.length < target.length) raf = requestAnimationFrame(tick);
      else { last = 0; if (done) { done(); done = null; } }
    };
    const kick = () => { if (!raf) raf = requestAnimationFrame(tick); };
    let pr = 0;
    return {
      push(d) { target += d; if (document.hidden) { bot.state.text = target; return; } kick(); },
      replace(t) { target = t; bot.state.text = t; bot.paint(); after(); },
      paint() { if (!pr) pr = requestAnimationFrame(() => { pr = 0; bot.paint(); after(); }); },
      finish() { return bot.state.text.length >= target.length || document.hidden ? (bot.state.text = target, Promise.resolve()) : new Promise(r => { done = r; kick(); setTimeout(() => { bot.state.text = target; r(); }, 2500); }); },
    };
  }

  // Desktop/web notifications when an answer finishes while the tab is in the background.
  function askNotify() {
    if (!('Notification' in window) || Notification.permission !== 'default' || localStorage.getItem('cairn.notifyAsked')) return;
    localStorage.setItem('cairn.notifyAsked', '1');
    Notification.requestPermission().catch(() => {});
  }
  function notifyDone(threadId, text) {
    if (!('Notification' in window) || Notification.permission !== 'granted') return;
    const body = String(text || '').replace(/```[\s\S]*?```/g, ' ').replace(/[#*_>`|]/g, '').replace(/\s+/g, ' ').trim().slice(0, 140) || 'Your answer is ready';
    try {
      const n = new Notification('Cairn replied', { body, tag: 'cairn-' + threadId, icon: '../icon-192.png' });
      n.onclick = () => { focus(); if (S.thread?.id !== threadId) openThread(threadId); n.close(); };
    } catch { /* some browsers only allow notifications from a service worker */ }
  }
  function stopStream() {
    if (!S.streaming) return;
    const id = S.streamThread;
    if (id) api(`/chatbot/threads/${encodeURIComponent(id)}/stop`, { method: 'POST' }).catch(() => {});
    S.streaming.abort();
  }
  function detachStream() { if (S.streaming) { S.streaming.abort(); S.streaming = null; S.streamThread = null; setBusy(false); } }
  function setBusy(on) { $('sendBtn').classList.toggle('hidden', on); $('stopBtn').classList.toggle('hidden', !on); }
  $('stopBtn').onclick = stopStream;
  $('composer').onsubmit = (e) => { e.preventDefault(); send(input.value); };
  input.addEventListener('keydown', (e) => {
    if (e.key === 'Enter' && !e.shiftKey && !e.isComposing && !(matchMedia('(pointer:coarse)').matches)) { e.preventDefault(); send(input.value); }
  });
  function autosize() { input.style.height = 'auto'; input.style.height = Math.min(input.scrollHeight, innerHeight * 0.4) + 'px'; }
  input.addEventListener('input', autosize);
  $('modes').onclick = (e) => { const b = e.target.closest('button'); if (!b) return; input.value = b.dataset.p; autosize(); input.focus(); input.setSelectionRange(input.value.length, input.value.length); };
  document.addEventListener('keydown', (e) => {
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') { e.preventDefault(); newChat(); }
    if (e.key === 'Escape') { if (!$('menu').classList.contains('hidden')) closeMenu(); else if (S.streaming) stopStream(); else if (S.art && $('panel').classList.contains('full')) $('panel').classList.remove('full'); }
    if (e.key === '/' && document.activeElement === document.body) { e.preventDefault(); input.focus(); }
  });

  // ---------------- Attachments ----------------
  function renderAttachments() {
    const row = $('attachRow');
    row.classList.toggle('hidden', !S.attachments.length);
    row.innerHTML = S.attachments.map((a, k) => `<div class="chip ${a.busy ? 'busy' : ''}">${a.kind === 'image' && a.preview ? `<img src="${esc(a.preview)}" alt="">` : ICON.file}<span>${esc(a.busy ? 'Reading ' + a.name + '…' : a.name)}</span><button type="button" class="x" data-k="${k}" aria-label="Remove">${ICON.x}</button></div>`).join('');
  }
  $('attachRow').onclick = (e) => { const b = e.target.closest('.x'); if (b) { S.attachments.splice(+b.dataset.k, 1); renderAttachments(); } };
  $('attachBtn').onclick = () => $('fileIn').click();
  $('fileIn').onchange = (e) => { addFiles([...e.target.files]); e.target.value = ''; };
  async function addFiles(files) {
    for (let f of files.slice(0, 6 - S.attachments.length)) {
      if (f.size > 100 * 1024 * 1024) { toast(`${f.name} is over 100 MB`); continue; }
      if (/^image\/(jpeg|png|webp)$/.test(f.type) && f.size > 1.5 * 1024 * 1024) f = await shrinkImage(f).catch(() => f);
      const a = { name: f.name, busy: true, kind: /^image\//.test(f.type) ? 'image' : 'text', preview: /^image\//.test(f.type) ? URL.createObjectURL(f) : '' };
      S.attachments.push(a); renderAttachments();
      try {
        const fd = new FormData(); fd.append('file', f, f.name);
        const j = await api('/chatbot/upload', { method: 'POST', body: fd });
        Object.assign(a, j, { busy: false, src: j.src ? blobUrl(j.src) : undefined });
        if (j.truncated) toast(`${f.name} is long; Cairn will read the first part`);
      } catch (err) { S.attachments.splice(S.attachments.indexOf(a), 1); toast(err.message); }
      renderAttachments();
    }
  }
  // Big photos are resized in the browser (longest side 2048 px) so they upload fast and stay sharp for the AI.
  async function shrinkImage(f) {
    const bmp = await createImageBitmap(f);
    const k = Math.min(1, 2048 / Math.max(bmp.width, bmp.height));
    const c = document.createElement('canvas'); c.width = Math.round(bmp.width * k); c.height = Math.round(bmp.height * k);
    c.getContext('2d').drawImage(bmp, 0, 0, c.width, c.height);
    const b = await new Promise(r => c.toBlob(r, 'image/jpeg', 0.86));
    return b ? new File([b], f.name.replace(/\.\w+$/, '') + '.jpg', { type: 'image/jpeg' }) : f;
  }
  input.addEventListener('paste', (e) => { const fs = [...(e.clipboardData?.files || [])]; if (fs.length) { e.preventDefault(); addFiles(fs); } });
  let dragN = 0;
  addEventListener('dragenter', (e) => { if (e.dataTransfer?.types?.includes('Files')) { dragN++; $('drop').classList.remove('hidden'); } });
  addEventListener('dragleave', () => { if (--dragN <= 0) { dragN = 0; $('drop').classList.add('hidden'); } });
  addEventListener('dragover', (e) => e.preventDefault());
  addEventListener('drop', (e) => { e.preventDefault(); dragN = 0; $('drop').classList.add('hidden'); if (e.dataTransfer?.files?.length) addFiles([...e.dataTransfer.files]); });

  // ---------------- Voice input (Groq Whisper on the server) ----------------
  let rec = null;
  $('micBtn').onclick = async () => {
    if (rec) { rec.stop(); return; }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      const chunks = []; rec = new MediaRecorder(stream);
      rec.ondataavailable = (e) => e.data.size && chunks.push(e.data);
      rec.onstop = async () => {
        stream.getTracks().forEach(t => t.stop()); $('micBtn').classList.remove('rec'); rec = null;
        const blob = new Blob(chunks, { type: chunks[0]?.type || 'audio/webm' });
        if (blob.size < 2000) return;
        input.placeholder = 'Transcribing…';
        try { const fd = new FormData(); fd.append('audio', blob, 'voice.webm'); const j = await api('/ai/stt', { method: 'POST', body: fd }); input.value = (input.value ? input.value + ' ' : '') + (j.text || '').trim(); autosize(); input.focus(); }
        catch (e) { toast(e.message); } finally { input.placeholder = 'Message Cairn'; }
      };
      rec.start(); $('micBtn').classList.add('rec');
      setTimeout(() => rec?.state === 'recording' && rec.stop(), 60_000);
    } catch { toast('Microphone permission is needed for voice input'); }
  };

  // ---------------- Page from the Cairn browser ----------------
  function setCtx(c) {
    S.ctx = c;
    const el = $('pageChip');
    el.classList.toggle('hidden', !c);
    if (c) { el.innerHTML = `${ICON.globe}<span><b>Page:</b> ${esc(c.title || c.url)}</span><button type="button" aria-label="Remove page">${ICON.x}</button>`; el.querySelector('button').onclick = clearCtx; }
  }
  function clearCtx() { setCtx(null); }

  // ---------------- Artifacts panel ----------------
  function addArtifact(a) {
    const list = S.artifacts.get(a.id) || [];
    if (!list.some(x => x.version === a.version)) { list.push(a); list.sort((x, y) => x.version - y.version); }
    S.artifacts.set(a.id, list);
  }
  let artView = 'preview', frame = null, pendingArt = null;
  function openArtifact(id, version, { auto } = {}) {
    const list = S.artifacts.get(id); if (!list) return;
    const a = list.find(x => x.version === version) || list[list.length - 1];
    if (auto && innerWidth < 900 && S.art?.id !== id) { S.art = a; return; } // on phones, don't cover the chat while streaming; the card opens it
    S.art = a; artView = a.type === 'code' || a.type === 'markdown' ? 'preview' : artView;
    $('panel').classList.remove('hidden');
    $('artTitle').textContent = a.title;
    $('artVer').innerHTML = list.map(x => `<option value="${x.version}" ${x.version === a.version ? 'selected' : ''}>v${x.version}</option>`).join('');
    $('artVer').classList.toggle('hidden', list.length < 2);
    $('artTabs').classList.toggle('hidden', a.type === 'code');
    $('artErr').classList.add('hidden');
    paintArtifact();
  }
  function paintArtifact() {
    const a = S.art; const body = $('artBody');
    $('artTabs').querySelectorAll('button').forEach(b => b.classList.toggle('on', b.dataset.v === artView));
    if (artView === 'code' || a.type === 'code') {
      const lang = { react: 'jsx', html: 'html', svg: 'xml', mermaid: 'plaintext', markdown: 'markdown' }[a.type] || a.language || '';
      body.innerHTML = md('```' + lang + '\n' + a.content + '\n```'); frame = null; return;
    }
    if (a.type === 'markdown') { body.innerHTML = `<div class="doc md">${md(a.content)}</div>`; frame = null; return; }
    body.innerHTML = '';
    frame = document.createElement('iframe');
    frame.setAttribute('sandbox', 'allow-scripts allow-popups allow-popups-to-escape-sandbox allow-forms allow-modals allow-downloads allow-pointer-lock');
    frame.setAttribute('allow', 'fullscreen; clipboard-write');
    frame.title = a.title;
    pendingArt = a;
    frame.src = 'sandbox.html';
    body.append(frame);
  }
  addEventListener('message', (e) => {
    if (!frame || e.source !== frame.contentWindow) return;
    if (e.data?.type === 'cairn-sandbox-ready' && pendingArt) { frame.contentWindow.postMessage({ type: 'cairn-render', artifact: { type: pendingArt.type, content: pendingArt.content, title: pendingArt.title } }, '*'); pendingArt = null; }
    if (e.data?.type === 'cairn-art-error' && S.art) { $('artErrTxt').textContent = e.data.message; $('artErr').classList.remove('hidden'); }
  });
  $('artFix').onclick = () => { const a = S.art; $('artErr').classList.add('hidden'); send(`The artifact "${a.title}" shows this error:\n${$('artErrTxt').textContent}\nPlease fix it.`); };
  $('artTabs').onclick = (e) => { const b = e.target.closest('button'); if (b && S.art) { artView = b.dataset.v; paintArtifact(); } };
  $('artVer').onchange = () => openArtifact(S.art.id, +$('artVer').value);
  $('artCopy').onclick = () => S.art && copyText(S.art.content);
  $('artDl').onclick = () => {
    const a = S.art; if (!a) return;
    const ext = { html: 'html', react: 'jsx', svg: 'svg', mermaid: 'mmd', markdown: 'md' }[a.type] || ({ javascript: 'js', typescript: 'ts', python: 'py', kotlin: 'kt', java: 'java', cpp: 'cpp', c: 'c', go: 'go', rust: 'rs', ruby: 'rb', php: 'php', css: 'css', json: 'json', sql: 'sql', bash: 'sh', shell: 'sh' }[a.language] || a.language || 'txt');
    const mime = a.type === 'html' ? 'text/html' : a.type === 'svg' ? 'image/svg+xml' : 'text/plain';
    const url = URL.createObjectURL(new Blob([a.content], { type: mime + ';charset=utf-8' }));
    const l = document.createElement('a'); l.href = url; l.download = (a.title.replace(/[^\w\- ]+/g, '').trim().replace(/\s+/g, '-').toLowerCase() || 'artifact') + '.' + ext; l.click();
    setTimeout(() => URL.revokeObjectURL(url), 2000);
  };
  $('artFull').onclick = () => $('panel').classList.toggle('full');
  function closeArtifact() { $('panel').classList.add('hidden'); $('panel').classList.remove('full'); S.art = null; frame = null; $('artBody').innerHTML = ''; }
  $('artClose').onclick = closeArtifact;

  // ---------------- Settings ----------------
  $('settingsBtn').onclick = async () => {
    closeSide();
    try { const j = await api('/chatbot/prefs'); S.prefs = j.prefs; S.memory = j.memory; } catch (e) { return toast(e.message); }
    const p = S.prefs;
    $('sAbout').value = p.about || ''; $('sInstr').value = p.instructions || ''; $('sLang').value = p.language || 'auto'; $('sStyle').value = p.style || 'balanced';
    $('sMem').checked = p.memory !== false; $('sTrusted').checked = !!p.trustedOnly;
    const guest = !auth.get();
    $('sMem').disabled = guest; $('clearMem').classList.toggle('hidden', guest);
    $('memHint').textContent = guest ? 'Sign in to a Cairn Account to let Cairn remember things about you.' : 'Cairn remembers useful facts you share, like your city or what you study.';
    renderMem(); $('sMsg').textContent = '';
    $('settings').showModal();
  };
  function renderMem() { $('memList').innerHTML = (S.memory || []).map(m => `<li><span>${esc(m.fact)}</span><button type="button" data-id="${esc(m.id)}" aria-label="Forget">${ICON.trash}</button></li>`).join(''); }
  $('memList').onclick = async (e) => { const b = e.target.closest('button'); if (!b) return; await api('/chatbot/memory/' + encodeURIComponent(b.dataset.id), { method: 'DELETE' }).catch(() => {}); S.memory = S.memory.filter(m => m.id !== b.dataset.id); renderMem(); };
  $('clearMem').onclick = async () => { if (!confirm('Forget everything Cairn remembers about you?')) return; await api('/chatbot/memory/all', { method: 'DELETE' }).catch(() => {}); S.memory = []; renderMem(); };
  $('clearChats').onclick = async () => { if (!confirm('Delete all your chats? This cannot be undone.')) return; await api('/chatbot/threads', { method: 'DELETE' }).catch(() => {}); $('settings').close(); newChat(); loadThreads(); toast('All chats deleted'); };
  $('sSave').onclick = async () => {
    try {
      S.prefs = (await api('/chatbot/prefs', { method: 'PUT', body: { about: $('sAbout').value, instructions: $('sInstr').value, language: $('sLang').value, style: $('sStyle').value, trustedOnly: $('sTrusted').checked, memory: $('sMem').checked } })).prefs;
      $('settings').close(); toast('Settings saved');
    } catch (e) { $('sMsg').textContent = e.message; }
  };

  // ---------------- Boot ----------------
  async function boot() {
    renderHome(); renderMe();
    const params = new URLSearchParams(location.search);
    const code = new URLSearchParams(location.hash.slice(1)).get('code');
    // One-time sign-in link from the Cairn browser (code in the fragment, never sent to servers in the URL).
    if (code) {
      history.replaceState(null, '', location.pathname + location.search);
      try {
        const r = await fetch(API + '/chatbot/link/redeem', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ code }) });
        const j = await r.json();
        if (r.ok) auth.set({ accessToken: j.accessToken, refreshToken: j.refreshToken, user: j.user }); else toast(j.error);
      } catch {}
      renderMe();
    }
    // Chats made as a guest move into the account after signing in.
    const guest = localStorage.getItem('cairn.chat.guest');
    if (auth.get() && guest) { try { await api('/chatbot/claim', { method: 'POST', body: { guest } }); localStorage.removeItem('cairn.chat.guest'); } catch (e) { if (e.status === 400) localStorage.removeItem('cairn.chat.guest'); } }

    fetch(API + '/chatbot/status').then(r => r.json()).then(s => { S.status = s; $('micBtn').classList.toggle('hidden', !s.voice || !navigator.mediaDevices?.getUserMedia || !window.MediaRecorder); }).catch(() => {});
    loadThreads(); loadLive('IN');
    const ctx = params.get('ctx'); const q = params.get('q'); const c = params.get('c');
    if (ctx) {
      try { const j = await api('/chatbot/context/' + encodeURIComponent(ctx)); setCtx({ id: ctx, url: j.url, title: j.title }); } catch (e) { toast(e.message); }
      history.replaceState(null, '', location.pathname);
    }
    if (c && !ctx) await openThread(c, false);
    else showHome(true);
    if (q) { history.replaceState(null, '', location.pathname); send(q); }
    else input.focus({ preventScroll: true });
  }
  boot();
})();
