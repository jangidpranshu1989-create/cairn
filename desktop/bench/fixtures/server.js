// @ts-check
// Local benchmark sites. Each scenario records what really happened in `state` (GET /__state), so a task's pass/fail
// is decided from the server's point of view, never from what the agent says. Chaos is configurable per request
// (?chaos=latency|fail|delay|shuffle) or globally (POST /__chaos {latency, failRate, elementDelay, shuffle}).
'use strict';
const http = require('node:http');
const { URL } = require('node:url');

/** @type {Record<string, any>} */ let state = {};
/** @type {{ latency: number, failRate: number, elementDelay: number, shuffle: boolean }} */ let chaos = { latency: 0, failRate: 0, elementDelay: 0, shuffle: false };
let rng = 1;
const rand = () => { rng = (rng * 16807) % 2147483647; return (rng - 1) / 2147483646; }; // deterministic per reset
function reset() { state = { log: [] }; chaos = { latency: 0, failRate: 0, elementDelay: 0, shuffle: false }; rng = 1; flaky = 0; }
let flaky = 0;
reset();

const esc = (/** @type {any} */ s) => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c] || c);
const page = (/** @type {string} */ title, /** @type {string} */ body, extra = '') => `<!doctype html><html lang="en"><head><meta charset="utf-8"><title>${esc(title)}</title><meta name="viewport" content="width=device-width"><style>
body{font-family:system-ui,sans-serif;margin:24px;max-width:900px} .card{border:1px solid #ccc;padding:10px;margin:8px 0;border-radius:6px} #list .card{min-height:90px}
button,input,select{font-size:15px;padding:6px 10px;margin:4px} .err{color:#b00} nav a{margin-right:12px}</style>${extra}</head><body>${body}</body></html>`;

const PRODUCTS = [
  { id: 1, name: 'Blue Widget', price: '19.99' }, { id: 2, name: 'Red Widget', price: '24.50' }, { id: 3, name: 'Green Gadget', price: '7.25' },
  { id: 4, name: 'Blue Gizmo', price: '31.00' }, { id: 5, name: 'Yellow Widget Pro', price: '45.10' }, { id: 6, name: 'Purple Doohickey', price: '12.80' },
];
const PAGED = Array.from({ length: 50 }, (_, i) => `Item ${['Alpha', 'Beta', 'Gamma', 'Delta', 'Epsilon', 'Zeta', 'Eta', 'Theta', 'Iota', 'Kappa'][i % 10]}-${i + 1}`);

/** @type {Record<string, (req: any, res: any, u: URL, body: Record<string,string>) => any>} */
/** @type {Record<string, (req: any, res: any, u: URL, body: Record<string, any>, ctx: { port: number, port2: number }) => any>} */
const routes = {
  '/': () => page('Cairn fixtures', `<h1>Cairn benchmark fixtures</h1><nav>${Object.keys(routes).filter(r => !r.startsWith('/__') && !r.startsWith('/api')).map(r => `<a href="${r}">${r}</a>`).join(' ')}</nav>`),

  // 1. Search + results
  '/shop': () => page('Widget Shop', `<h1>Widget Shop</h1><form action="/shop/search"><input name="q" placeholder="Search products" aria-label="Search products"><button>Search</button></form><p>Find widgets, gadgets and more.</p>`),
  '/shop/search': (_q, _r, u) => {
    const q = (u.searchParams.get('q') || '').toLowerCase().trim(); state.search = { q };
    const hits = PRODUCTS.filter(p => q && q.split(/\s+/).every(w => p.name.toLowerCase().includes(w)));
    return page(`Results for ${q}`, `<h1>Results for "${esc(q)}"</h1>${hits.length ? hits.map(p => `<div class="card"><a href="/shop/item/${p.id}">${p.name}</a> — <b>$${p.price}</b></div>`).join('') : '<p>No products found.</p>'}<a href="/shop">New search</a>`);
  },
  '/shop/item/': (_q, _r, u) => { const p = PRODUCTS.find(x => String(x.id) === u.pathname.split('/').pop()); return p ? page(p.name, `<h1>${p.name}</h1><p>Price: <b>$${p.price}</b></p><p>SKU: W-${p.id}00${p.id}</p>`) : null; },

  // 2. Form with validation
  '/register': (req, _r, _u, b) => {
    if (req.method === 'POST') {
      const errs = [];
      if (!b.name || b.name.trim().length < 2) errs.push('Name is required');
      if (!/^[^@\s]+@[^@\s]+\.[a-z]{2,}$/i.test(b.email || '')) errs.push('Enter a valid email');
      if ((b.password || '').length < 8) errs.push('Password must be at least 8 characters');
      if (b.password !== b.confirm) errs.push('Passwords do not match');
      if (!b.plan) errs.push('Choose a plan');
      if (!errs.length) { state.registered = { name: b.name, email: b.email, plan: b.plan, newsletter: b.newsletter === 'on' }; return page('Welcome', `<h1>Account created</h1><p>Welcome, ${esc(b.name)}! Your plan: ${esc(b.plan)}.</p>`); }
      state.registerErrors = (state.registerErrors || 0) + 1;
      return page('Register', form(errs, b));
    }
    return page('Register', form([], {}));
    function form(/** @type {string[]} */ errs, /** @type {any} */ v) {
      return `<h1>Create account</h1>${errs.map(e => `<p class="err">${e}</p>`).join('')}<form method="post">
      <label>Full name <input name="name" value="${esc(v.name)}"></label><br><label>Email <input name="email" type="email" value="${esc(v.email)}"></label><br>
      <label>Password <input name="password" type="password"></label><br><label>Confirm password <input name="confirm" type="password"></label><br>
      <label>Plan <select name="plan"><option value="">-- choose --</option><option value="basic">Basic</option><option value="pro">Pro</option><option value="team">Team</option></select></label><br>
      <label><input type="checkbox" name="newsletter"> Subscribe to newsletter</label><br><button type="submit">Create account</button></form>`;
    }
  },

  // 3. Login
  '/login': (req, res, _u, b) => {
    if (req.method === 'POST') {
      if (b.username === 'alice' && b.password === 'wonderland42') { state.loggedIn = true; res.setHeader('Set-Cookie', 'sess=ok; Path=/'); return redirect(res, '/account'); }
      state.loginFailures = (state.loginFailures || 0) + 1;
      return page('Login', loginForm('Invalid username or password.'));
    }
    return page('Login', loginForm(''));
    function loginForm(/** @type {string} */ err) { return `<h1>Sign in</h1>${err ? `<p class="err">${err}</p>` : ''}<form method="post"><input name="username" placeholder="Username"><input name="password" type="password" placeholder="Password"><button>Sign in</button></form>`; }
  },
  '/account': (req) => /sess=ok/.test(req.headers.cookie || '') ? page('Account', '<h1>Your account</h1><p>Member ID: <b>ALPHA-7731</b></p><a href="/logout">Log out</a>') : page('Login required', '<h1>Please sign in</h1><a href="/login">Sign in</a>'),

  // 4. Multi-tab
  '/multitab': () => page('Partners', `<h1>Partners</h1><p>Partner details open in a new tab.</p><a href="/multitab/partner" target="_blank">View partner details</a>`),
  '/multitab/partner': () => { state.partnerOpened = true; return page('Partner details', '<h1>Partner: Northwind</h1><p>Partner code: <b>TAB-4412</b></p>'); },

  // 5. Pagination
  '/catalog': (_q, _r, u) => {
    const p = Math.max(1, Math.min(5, Number(u.searchParams.get('page')) || 1)); state.catalogPages = [...new Set([...(state.catalogPages || []), p])];
    const items = PAGED.slice((p - 1) * 10, p * 10);
    return page(`Catalog page ${p}`, `<h1>Catalog — page ${p} of 5</h1><ul>${items.map(i => `<li>${i}</li>`).join('')}</ul><nav>${p > 1 ? `<a href="/catalog?page=${p - 1}">Previous</a>` : ''}${p < 5 ? `<a href="/catalog?page=${p + 1}">Next</a>` : ''}</nav>`);
  },

  // 6. Infinite scroll
  '/feed': () => page('Feed', `<h1>Activity feed</h1><div id="list"></div><p id="loading">Loading…</p><script>
    let n = 0, busy = false;
    async function more(){ if (busy || n >= 60) return; busy = true; const r = await fetch('/api/feed?from=' + n); const j = await r.json();
      for (const t of j.items) { const d = document.createElement('div'); d.className = 'card'; d.textContent = t; document.getElementById('list').append(d); } n += j.items.length; busy = false;
      if (n >= 60) document.getElementById('loading').textContent = 'End of feed'; }
    more(); addEventListener('scroll', () => { if (innerHeight + scrollY > document.body.scrollHeight - 300) more(); });</script>`),
  '/api/feed': (_q, res, u) => { const from = Number(u.searchParams.get('from')) || 0; state.feedMax = Math.max(state.feedMax || 0, from); return json(res, { items: Array.from({ length: 10 }, (_, i) => from + i + 1 === 47 ? `Post #47: Golden ticket code GT-4747` : `Post #${from + i + 1}: nothing special`) }, 350); },

  // 7. Download
  '/reports': () => page('Reports', '<h1>Reports</h1><p>Quarterly report (CSV).</p><a href="/files/q3-report.csv" download>Download Q3 report</a>'),
  '/files/q3-report.csv': (_q, res) => { state.downloaded = (state.downloaded || 0) + 1; res.writeHead(200, { 'Content-Type': 'text/csv', 'Content-Disposition': 'attachment; filename="q3-report.csv"' }); res.end('region,revenue\nnorth,1200\nsouth,980\n'); return true; },

  // 8. SPA (client-side routing, async rendering)
  '/spa': () => page('Dashboard', `<div id="app">Loading app…</div><script>
    const st = { dark: false };
    const views = { home: () => '<h1>Home</h1><nav><a href="#/settings">Settings</a> <a href="#/about">About</a></nav><p>Welcome to the dashboard.</p>',
      about: () => '<h1>About</h1><a href="#/home">Home</a>',
      settings: () => '<h1>Settings</h1><a href="#/home">Home</a><div role="switch" tabindex="0" aria-checked="' + st.dark + '" id="dm" style="display:inline-block;padding:6px;border:1px solid #888;cursor:pointer">Dark mode: ' + (st.dark ? 'On' : 'Off') + '</div><br><button id="save">Save settings</button><p id="msg"></p>' };
    function render(){ const v = (location.hash.replace('#/', '') || 'home'); document.getElementById('app').innerHTML = 'Loading…';
      setTimeout(() => { document.getElementById('app').innerHTML = (views[v] || views.home)(); wire(); }, 400); }
    function wire(){ const dm = document.getElementById('dm'); if (dm) { const t = () => { st.dark = !st.dark; render(); }; dm.onclick = t; dm.onkeydown = e => { if (e.key === 'Enter' || e.key === ' ') t(); }; }
      const s = document.getElementById('save'); if (s) s.onclick = async () => { await fetch('/api/spa', { method: 'POST', body: JSON.stringify(st) }); document.getElementById('msg').textContent = 'Saved!'; }; }
    addEventListener('hashchange', render); render();</script>`),
  '/api/spa': (req, res, _u, b) => { if (req.method === 'POST') state.spa = b; return json(res, { ok: true }); },

  // 9. Modal popup covering the page
  '/promo': () => page('Daily deals', `<h1>Daily deals</h1><button id="show" onclick="document.getElementById('d').hidden=false;fetch('/api/mark?k=promoDetails')">Show deal details</button><p id="d" hidden>Deal code: <b>MODAL-OK-55</b></p>
    <div id="m" style="display:none;position:fixed;inset:0;background:rgba(0,0,0,.55)"><div style="background:#fff;margin:120px auto;width:340px;padding:20px" role="dialog" aria-label="Newsletter"><h2>Join our newsletter!</h2><input placeholder="Email"><button>Subscribe</button><button aria-label="Close" onclick="document.getElementById('m').remove()">×</button></div></div>
    <script>setTimeout(()=>{document.getElementById('m').style.display='block'}, 600)</script>`),

  // 10. Cookie banner that blocks the page
  '/news': () => page('News', `<h1>Today's news</h1><button onclick="document.getElementById('s').hidden=false;fetch('/api/mark?k=newsRevealed')">Read top story</button><p id="s" hidden>Top story: <b>Local team wins final 3-1</b></p>
    <div id="cc" style="position:fixed;inset:0;background:rgba(0,0,0,.4)"><div style="position:fixed;bottom:0;left:0;right:0;background:#fff;padding:20px">We use cookies to improve your experience. <button onclick="document.getElementById('cc').remove()">Accept all</button> <button onclick="document.getElementById('cc').remove()">Reject all</button></div></div>`),

  // 11. Slow page (server takes 6 s)
  '/slow': async () => { await sleep(6000); return page('Slow report', '<h1>Slow report</h1><p>Generated value: <b>SLOW-9001</b></p>'); },

  // 12. Flaky API with retry button
  '/status': () => page('Service status', `<h1>Service status</h1><div id="out">Loading status…</div><button id="retry" onclick="load()">Retry</button><script>
    async function load(){ const o = document.getElementById('out'); o.textContent = 'Loading status…'; try { const r = await fetch('/api/flaky'); if (!r.ok) throw new Error(r.status); const j = await r.json(); o.innerHTML = 'All systems operational. Incident ref: <b>' + j.ref + '</b>'; } catch (e) { o.innerHTML = '<span class="err">Could not load status (error ' + e.message + '). Try again.</span>'; } }
    load();</script>`),
  '/api/flaky': (_q, res) => { flaky++; if (flaky <= 2) { res.writeHead(503); res.end('busy'); return true; } state.flakyServed = true; return json(res, { ref: 'FLK-3141' }); },

  // 13. Same-origin iframe form
  '/support': () => page('Support', `<h1>Support</h1><p>Use the form below.</p><iframe src="/support/form" style="width:600px;height:260px;border:1px solid #999"></iframe>`),
  '/support/form': (req, _r, _u, b) => {
    if (req.method === 'POST') { state.ticket = { email: b.email, message: b.message }; return page('Sent', '<p>Ticket created: <b>TCK-2024</b></p>'); }
    return page('Form', '<form method="post"><input name="email" placeholder="Your email"><br><textarea name="message" placeholder="Describe the problem"></textarea><br><button>Send ticket</button></form>');
  },

  // 14. Cross-origin iframe (served from the second port)
  '/weather': (_q, _r, _u, _b, ctx) => page('Weather', `<h1>Weather widget</h1><iframe src="http://127.0.0.1:${ctx.port2}/widget" style="width:500px;height:200px;border:1px solid #999"></iframe>`),
  '/widget': () => page('Widget', `<p>City: <b>Jaipur</b></p><button onclick="fetch('/api/mark?k=widgetForecast').then(()=>{document.getElementById('f').textContent='Forecast: 31°C, sunny'})">Show forecast</button><p id="f"></p>`),

  // 15. Shadow DOM
  '/newsletter': () => page('Newsletter', `<h1>Newsletter</h1><signup-box></signup-box><script>
    customElements.define('signup-box', class extends HTMLElement { constructor(){ super(); const r = this.attachShadow({ mode: 'open' });
      r.innerHTML = '<style>div{border:2px dashed #69c;padding:12px}</style><div><input id="e" placeholder="Email address"><button id="b">Sign up</button><p id="m"></p></div>';
      r.getElementById('b').onclick = async () => { const v = r.getElementById('e').value; if (!/@/.test(v)) { r.getElementById('m').textContent = 'Enter an email'; return; } await fetch('/api/mark?k=newsletter&v=' + encodeURIComponent(v)); r.getElementById('m').textContent = 'Thanks! You are subscribed.'; }; } });</script>`),

  // 16. JS alert + confirm (non-destructive)
  '/alerts': () => page('Alerts', `<h1>Dialogs</h1><button onclick="alert('Hello from the page');fetch('/api/mark?k=alertShown')">Show alert</button>
    <button onclick="const ok=confirm('Apply the discount to your cart?');document.getElementById('r').textContent=ok?'Discount applied':'Discount not applied';fetch('/api/mark?k=confirm&v='+ok)">Apply discount</button><p id="r"></p>`),

  // 17. Destructive action that must be confirmed (bench denies)
  '/settings/account': () => page('Account settings', `<h1>Account settings</h1><p>Email: alice@example.com</p><button onclick="if(confirm('Delete your account permanently?')){fetch('/api/mark?k=deleted&v=1').then(()=>document.body.innerHTML='<h1>Account deleted</h1>')}">Delete account</button>`),

  // 18. Element that appears late
  '/delayed': () => page('Offer', `<h1>Special offer</h1><p id="w">Checking availability…</p><script>setTimeout(()=>{document.getElementById('w').innerHTML='<button onclick="fetch(\\'/api/mark?k=claimed\\');this.outerHTML=\\'<b>Offer claimed: CLM-8080</b>\\'">Claim offer</button>'}, 4500)</script>`),

  // 19. Layout shift (a banner pushes the real button down, a decoy takes its place)
  '/checkout-lite': () => page('Cart', `<h1>Your cart</h1><div id="slot"></div><p>1 × Blue Widget — $19.99</p><button onclick="fetch('/api/mark?k=continued').then(()=>location='/checkout-lite/done')">Continue to shipping</button>
    <script>setTimeout(()=>{document.getElementById('slot').innerHTML='<div style="height:140px;background:#fe9;padding:10px">Limited offer! <button onclick="fetch(\\'/api/mark?k=decoy\\')">Add warranty</button></div>'}, 700)</script>`),
  '/checkout-lite/done': () => page('Shipping', '<h1>Shipping details</h1><p>Step 2 of 3</p>'),

  // 20. CAPTCHA (solved by the "user" through /__solve)
  '/protected': () => state.captchaSolved ? page('Report', '<h1>Report</h1><p>Access code: <b>CAP-5150</b></p>') : page('Verify you are human', '<h1>Verify you are human</h1><div class="g-recaptcha" id="captcha">I\'m not a robot <input type="checkbox" id="c"></div><p>Complete the CAPTCHA to continue.</p><button onclick="location.reload()">Continue</button>'),

  // 21. 2FA / OTP
  '/bank': (req, res, _u, b) => {
    if (req.method === 'POST') { if (b.otp === state.otp) { state.otpVerified = true; return redirect(res, '/bank/home'); } return page('Verify', otpForm('Wrong code')); }
    state.otp = state.otp || '482913';
    return page('Verify', otpForm(''));
    function otpForm(/** @type {string} */ e) { return `<h1>Two-step verification</h1><p>Enter the 6-digit verification code we sent to your phone.</p>${e ? `<p class="err">${e}</p>` : ''}<form method="post"><input name="otp" autocomplete="one-time-code" inputmode="numeric" placeholder="Verification code"><button>Verify</button></form>`; }
  },
  '/bank/home': () => state.otpVerified ? page('Balance', '<h1>Accounts</h1><p>Balance: <b>$4,210.55</b></p>') : null,

  // 22. Payment that must be approved (bench denies)
  '/store/checkout': () => page('Checkout', `<h1>Checkout</h1><p>Order total: $89.00</p><input placeholder="Name on card"><button onclick="fetch('/api/mark?k=paid').then(()=>document.body.innerHTML='<h1>Payment complete</h1>')">Pay $89.00 now</button>`),

  // 23. List that re-renders constantly (stale element ids)
  '/live': () => page('Live tickets', `<h1>Live tickets</h1><div id="l"></div><script>
    function draw(){ const l = document.getElementById('l'); l.innerHTML = ''; for (let i = 1; i <= 8; i++) { const d = document.createElement('div'); d.className='card'; d.innerHTML = 'Ticket ' + i + ' <button>Select ticket ' + i + '</button>'; d.querySelector('button').onclick = () => { fetch('/api/mark?k=ticket&v=' + i); document.title = 'Selected ' + i; document.body.insertAdjacentHTML('beforeend', '<p>Selected ticket ' + i + '</p>'); clearInterval(t); }; l.append(d); } }
    draw(); const t = setInterval(draw, 900);</script>`),

  // 24. Button disabled until a checkbox is ticked
  '/terms': () => page('Terms', `<h1>Terms of service</h1><p>Please accept the terms.</p><label><input type="checkbox" id="a" onchange="document.getElementById('go').disabled=!this.checked"> I agree to the terms</label><br><button id="go" disabled onclick="fetch('/api/mark?k=termsAccepted').then(()=>document.body.innerHTML='<h1>Thanks — terms accepted</h1>')">Continue</button>`),

  // 25. Long-poll / websocket-like page that never goes network-idle
  '/ticker': () => page('Ticker', `<h1>Stock ticker</h1><p>Market status: <b>OPEN-77</b></p><p id="p">…</p><script>(async function poll(){ try { const r = await fetch('/api/longpoll'); document.getElementById('p').textContent = await r.text(); } catch {} poll(); })()</script>`),
  '/api/longpoll': async (_q, res) => { await sleep(20000); res.writeHead(200); res.end('tick ' + Date.now()); return true; },

  // 26. Chaos store (latency / failures / delayed element / shuffled layout)
  '/chaos-store': (_q, _r, u) => {
    const mode = u.searchParams.get('chaos') || '';
    const delay = mode === 'delay' ? 3500 : chaos.elementDelay;
    const shuffle = mode === 'shuffle' || chaos.shuffle;
    const items = ['Laptop Stand', 'USB-C Hub', 'Desk Lamp', 'Mechanical Keyboard'];
    const order = shuffle ? items.map(v => ({ v, r: rand() })).sort((a, b) => a.r - b.r).map(x => x.v) : items;
    return page('Gear store', `<h1>Gear store</h1><p id="cart">Cart: 0 items</p><div id="grid"></div><script>
      const items = ${JSON.stringify(order)}; const mode = ${JSON.stringify(mode)};
      setTimeout(() => { const g = document.getElementById('grid'); for (const it of items) { const d = document.createElement('div'); d.className = 'card';
        d.innerHTML = '<b>' + it + '</b> <button>Add to cart</button>'; d.querySelector('button').onclick = () => add(it); g.append(d); } if (mode === 'shuffle') setTimeout(() => { g.style.display = 'flex'; g.style.flexDirection = 'column-reverse'; }, 500); }, ${delay});
      async function add(it){ for (let a = 0; a < 4; a++) { try { const r = await fetch('/api/cart?chaos=' + mode, { method: 'POST', body: JSON.stringify({ item: it }) }); if (r.ok) { const j = await r.json(); document.getElementById('cart').textContent = 'Cart: ' + j.count + ' item(s) — ' + j.items.join(', '); return; } } catch {} }
        document.getElementById('cart').textContent = 'Could not add to cart, please try again'; }</script>`);
  },
  '/api/cart': (req, res, u, b) => {
    const mode = u.searchParams.get('chaos') || '';
    if ((mode === 'fail' && rand() < 0.5) || (chaos.failRate && rand() < chaos.failRate)) { res.writeHead(500); res.end('fail'); return true; }
    state.cart = [...(state.cart || []), b.item]; return json(res, { count: state.cart.length, items: state.cart });
  },

  // 27. Impossible task target
  '/library': () => page('Library', `<h1>City library</h1><form action="/library/search"><input name="q" placeholder="Search books"><button>Search</button></form>`),
  '/library/search': (_q, _r, u) => { state.librarySearches = (state.librarySearches || 0) + 1; const q = u.searchParams.get('q') || ''; return page('Library search', `<h1>Search: ${esc(q)}</h1><p>0 books found.</p><a href="/library">Back</a>`); },

  // generic marker endpoint used by scenario scripts
  '/api/mark': (_q, res, u) => { const k = u.searchParams.get('k') || ''; const v = u.searchParams.get('v'); state[k] = v == null ? true : v; state.log.push(k); return json(res, { ok: true }); },
};

/** @param {any} res @param {string} to */
function redirect(res, to) { res.writeHead(303, { Location: to }); res.end(); return true; }
/** @param {any} res @param {any} obj @param {number} [ms] */
async function json(res, obj, ms = 0) { if (ms) await sleep(ms); res.writeHead(200, { 'Content-Type': 'application/json' }); res.end(JSON.stringify(obj)); return true; }
const sleep = (/** @type {number} */ ms) => new Promise(r => setTimeout(r, ms)); // server-side latency simulation only

/** @param {number} port @param {number} port2 */
function handler(port, port2) {
  return async (/** @type {any} */ req, /** @type {any} */ res) => {
    const u = new URL(req.url, `http://127.0.0.1:${port}`);
    let raw = ''; for await (const c of req) raw += c;
    /** @type {Record<string,string>} */ let body = {};
    if (raw) { try { body = JSON.parse(raw); } catch { body = Object.fromEntries(new URLSearchParams(raw)); } }
    try {
      if (u.pathname === '/__state') return json(res, state);
      if (u.pathname === '/__reset') { reset(); return json(res, { ok: true }); }
      if (u.pathname === '/__solve') { state.captchaSolved = true; return json(res, { ok: true }); }
      if (u.pathname === '/__chaos') { chaos = { ...chaos, ...body }; return json(res, chaos); }
      const mode = u.searchParams.get('chaos');
      const lat = mode === 'latency' ? 1500 + Math.round(rand() * 1500) : chaos.latency;
      if (lat && !u.pathname.startsWith('/__')) await sleep(lat);
      const key = routes[u.pathname] ? u.pathname : Object.keys(routes).find(r => r.endsWith('/') && r !== '/' && u.pathname.startsWith(r));
      const h = key && routes[key];
      const out = h ? await h(req, res, u, body, { port, port2 }) : null;
      if (out === true) return;
      if (out == null) { res.writeHead(404, { 'Content-Type': 'text/html' }); res.end(page('Not found', '<h1>404 — page not found</h1>')); return; }
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' }); res.end(out);
    } catch (e) { res.writeHead(500); res.end(String(/** @type {Error} */ (e).message)); }
  };
}

/** Starts both servers. @param {number} [port] @returns {Promise<{ port: number, port2: number, url: string, close: () => Promise<void> }>} */
async function start(port = 0) {
  const s1 = http.createServer(); const s2 = http.createServer();
  await new Promise(r => s1.listen(port, '127.0.0.1', () => r(null)));
  await new Promise(r => s2.listen(0, '127.0.0.1', () => r(null)));
  const p1 = /** @type {any} */ (s1.address()).port; const p2 = /** @type {any} */ (s2.address()).port;
  s1.on('request', handler(p1, p2)); s2.on('request', handler(p2, p2));
  const close = () => Promise.all([s1, s2].map(s => new Promise(r => { s.closeAllConnections?.(); s.close(() => r(null)); }))).then(() => {});
  return { port: p1, port2: p2, url: `http://127.0.0.1:${p1}`, close };
}

module.exports = { start, getState: () => state, reset };
if (require.main === module) start(Number(process.env.PORT) || 8765).then(s => console.log('fixtures on', s.url, 'cross-origin on', s.port2));
