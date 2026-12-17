// @ts-check
// Tool definitions (OpenAI function-calling schema) + implementations for the Cairn agent.
const dom = require('./dom');
const actions = require('./actions');
const { driverFor } = require('./driver');
const shopping = require('./shopping');
const pageTools = require('../page-tools');
const store = require('../store');
const cloud = require('../cloud');

const fn = (name, description, properties = {}, required = []) => ({ type: 'function', function: { name, description, parameters: { type: 'object', properties, required } } });
const S = (d) => ({ type: 'string', description: d });
const N = (d) => ({ type: 'number', description: d });
const B = (d) => ({ type: 'boolean', description: d });

const DEFS = [
  fn('web_search', 'Search the web and get top results (title, url, snippet). Use for facts, finding pages, reviews.', { query: S('search query') }, ['query']),
  fn('compare_prices', 'Search many trusted online stores in parallel (in the background) for a product and return listings ranked by price with trust scores. ALWAYS use this for "cheapest / best price / sasta" shopping requests.', { product: S('precise product, e.g. "iPhone 16 128GB"'), country: S('ISO country: IN, US, GB. Default from settings') }, ['product']),
  fn('open_url', 'Open a URL in the visible agent tab (user can watch).', { url: S('absolute URL'), new_tab: B('open in a new tab') }, ['url']),
  fn('read_page', 'Get the current page: url, title, numbered interactive elements (including inside iframes and shadow DOM) and visible text. Actions already return a short "Page now" view; call this for the full list.'),
  fn('click', 'Click an element by its [id] from read_page.', { id: N('element id') }, ['id']),
  fn('click_text', 'Click the visible button/link whose text best matches (e.g. "Add to Cart"). Use when you know the label.', { text: S('visible label') }, ['text']),
  fn('type', 'Type text into an input by [id]. Replaces existing text.', { id: N('element id'), text: S('text to type'), submit: B('press Enter after typing') }, ['id', 'text']),
  fn('select_option', 'Choose an option in a <select> by [id].', { id: N('element id'), option: S('option text or value') }, ['id', 'option']),
  fn('scroll', 'Scroll the page.', { direction: { type: 'string', enum: ['down', 'up', 'top', 'bottom'] } }, ['direction']),
  fn('press_key', 'Press a keyboard key on the page (focused element).', { key: { type: 'string', enum: ['Enter', 'Escape', 'Tab', 'ArrowDown', 'ArrowUp', 'ArrowLeft', 'ArrowRight', 'Backspace', 'Space', 'PageDown', 'PageUp'] } }, ['key']),
  fn('go_back', 'Go back in the agent tab history.'),
  fn('wait', 'Wait until the page is ready, or until some text appears (for_text). Returns early as soon as it is true.', { seconds: N('max seconds, 1-15'), for_text: S('optional text to wait for') }),
  fn('list_tabs', 'List the tabs the agent opened (e.g. after a link opened a new tab).'),
  fn('switch_tab', 'Make another agent tab current, by id from list_tabs.', { id: N('tab id') }, ['id']),
  fn('read_article', 'Read the main article text of a URL in the BACKGROUND without disturbing the user (or the current page if url omitted). Use for "read this Wikipedia article to me".', { url: S('article URL (optional)') }),
  fn('read_aloud', 'Speak text aloud to the user with text-to-speech. source="last_article" speaks the article fetched by read_article; source="text" speaks the given text (e.g. a summary).', { source: { type: 'string', enum: ['last_article', 'text'] }, text: S('text when source=text'), language: S('BCP-47 like en-IN, hi-IN') }, ['source']),
  fn('summarize_page', 'Summarize the current page and show it to the user.'),
  fn('make_mindmap', 'Create a visual mind map of the current page and open it.'),
  fn('save_pdf', 'Save as PDF. source="page" prints the current page; "last_article" makes a clean reader PDF of the last read_article; "summary" saves the last summary.', { source: { type: 'string', enum: ['page', 'last_article', 'summary'] } }, ['source']),
  fn('screenshot', 'Take a screenshot of the current page. full=true captures the entire scrolling page (long screenshot).', { full: B('full page') }),
  fn('download_file', 'Download a file from a URL to the Cairn downloads folder.', { url: S('file URL'), filename: S('optional name') }, ['url']),
  fn('send_to_phone', 'Send a file to the user\'s paired Android phone and save it in a folder there (e.g. "Documents/Wikipedia"). file="last" sends the most recent PDF/screenshot/download.', { file: S('"last" or absolute path'), folder: S('folder on phone') }, ['file']),
  fn('request_approval', 'REQUIRED before placing an order, paying, or any irreversible purchase. Sends an approval pop-up to the user\'s phone (biometric). Returns approved/denied.', { kind: { type: 'string', enum: ['payment', 'purchase', 'sensitive'] }, title: S('short, e.g. "Pay ₹69,900 to Flipkart"'), amount: S('e.g. ₹69,900'), merchant: S('store'), item: S('item name') }, ['kind', 'title']),
  fn('ask_user', 'Ask the user a question and wait for the answer (e.g. choose a variant, confirm address, or ask the user to log in / enter an OTP in the tab themselves and reply "done" — never ask for the OTP itself).', { question: S('question in the user\'s language') }, ['question']),
  fn('show_products', 'Display product comparison cards to the user. Pass indices from the last compare_prices results in the order to show (best first).', { indices: { type: 'array', items: { type: 'number' } }, headline: S('one-line headline') }, ['indices']),
];

// Labels that place an order or move money, in English and Hindi ("Place order", "Pay ₹84,490", "ऑर्डर करें", "भुगतान करें").
const FINAL_ACTION = /place (your )?order|pay(ment)?\s*(now|securely|₹|rs\.?|inr|\$|£|€|\d)|confirm (and pay|order|purchase|payment|booking)|complete (purchase|order|payment|booking)|proceed to pay|make payment|submit order|pay with|pay using|authori[sz]e payment|ऑर्डर (करें|दें|प्लेस)|भुगतान|पेमेंट/i;
// On a checkout / payment page even a generic or icon-only button ("Continue", "Next", "→", "") can be the paying click.
const CONTINUE_ACTION = /^\s*$|continue|proceed|confirm|submit|next|done|ok\b|verify|pay|buy|order|use this|आगे|जारी|पुष्टि|→|›|>/i;
// A checkout button that names a later, non-paying step ("Continue to shipping", "Next: delivery address"). Anything that
// mentions paying, ordering or buying is never exempt.
const STEP_ACTION = /^(continue|proceed|next|go)\b[\s:,-]*(to\s+)?(the\s+)?(shipping|delivery|address|shipping address|delivery address|review|contact( details| info(rmation)?)?)\b/i;
const NOT_A_STEP = /pay|order|buy|purchase|confirm|₹|\$|£|€|भुगतान/i;
const PAY_URL = /\/(checkout|payment|payments|pay|buy|order-?summary|place-?order|billing)(\b|\/|\?|$)|[?&](step|stage)=(pay|payment)|razorpay|paytm|payu|cashfree|billdesk|ccavenue|stripe\.com\/pay|checkout\.stripe|phonepe|juspay/i;

/** The order total shown on a checkout page (e.g. "₹84,490"), or '' when none is visible. */
async function pageAmount(w) {
  return String(await dom.run(w, () => {
    const t = (document.body && document.body.innerText || '').slice(0, 200000);
    const re = /(order total|grand total|total payable|amount payable|total amount|amount to pay|you pay|to pay|total|कुल)[^\n\d₹]{0,20}(₹|rs\.?|inr)\s*([\d,]+(?:\.\d{1,2})?)/gi;
    let m, best = '', rank = 99;
    while ((m = re.exec(t))) { const r = /order total|grand total|payable|amount to pay|you pay/i.test(m[1]) ? 0 : 1; if (r <= rank) { rank = r; best = '₹' + m[3]; } }
    return best;
  })).slice(0, 30);
}

async function onPaymentPage(w) {
  if (!w) return false;
  if (PAY_URL.test(w.getURL() || '')) return true;
  const st = await dom.pageState(w).catch(() => ({}));
  return !!(st.payment || st.paymentForm);
}

async function guardFinal(ctx, label, w) {
  const finalLabel = FINAL_ACTION.test(label || '');
  const step = STEP_ACTION.test((label || '').trim()) && !NOT_A_STEP.test(label || '');
  if (!finalLabel && (step || !(CONTINUE_ACTION.test(label || '') && await onPaymentPage(w)))) return null;
  if (ctx.approved) { ctx.approved = false; return null; } // one approval == one final click
  return `BLOCKED: "${(label || 'this button').slice(0, 60)}" ${finalLabel ? 'looks like placing an order or paying' : 'is on a checkout/payment page and may place the order'}. Call request_approval first (with the exact amount shown on the page, merchant, item), then retry this click only if approved.`;
}

/** Enter / submit on a checkout page can place the order just like the Pay button, so it needs the same approval. */
async function guardEnter(ctx, w) {
  if (!(await onPaymentPage(w))) return null;
  if (ctx.approved) { ctx.approved = false; return null; }
  return 'BLOCKED: pressing Enter on this checkout/payment page may place the order or pay. Call request_approval first (with the exact amount shown on the page, merchant, item), then retry only if approved.';
}


// Actions that delete, send or otherwise can't be undone. Clicking them needs the user's confirmation.
const DESTRUCTIVE = /\b(delete|remove (my |this )?account|send( (now|message|email|invite|money))?$|unsubscribe|deactivate|transfer( funds| money)?|close (my |this )?account|cancel (my |this )?(order|subscription|membership|booking)|erase|wipe|empty (the )?(trash|bin)|permanently|factory reset|revoke|terminate|withdraw)\b|हटाएं|मिटाएं|भेजें/i;

/** Confirmation gate for destructive clicks (independent of payments). @param {any} ctx @param {string} label @param {any} w */
async function guardDestructive(ctx, label, w) {
  const l = String(label || '').trim();
  if (!l || l.length > 60 || !DESTRUCTIVE.test(l)) return null;
  if (ctx.confirmedLabel && ctx.confirmedLabel === l) { ctx.confirmedLabel = ''; return null; }
  if (!ctx.confirmAction) return `BLOCKED: "${l}" looks irreversible and there is no way to ask the user. Do not click it; tell the user.`;
  ctx.step('lock', `Asking you before "${l.slice(0, 40)}"`);
  const ok = await ctx.confirmAction({ action: l, url: w.getURL(), kind: 'destructive' });
  if (ok) return null;
  return `BLOCKED: the user did NOT allow "${l}". Do not try it another way. Tell the user it was not done.`;
}

/** Notes about the page's state that change what the agent should do. @param {any} w */
async function stateNotes(w) {
  const st = await dom.pageState(w).catch(() => ({}));
  return [st.captcha && 'NOTE: a CAPTCHA/human check is shown — use ask_user to have the user solve it in the tab (do not try to solve it).', st.otp && 'NOTE: page asks for an OTP/verification code — use ask_user to have the user enter it in the tab themselves and reply "done" (never ask for the code in chat).', st.hasPassword && 'NOTE: login form present. Use credentials only if the user gave them in the task; otherwise ask_user to log in.', st.payment && 'NOTE: this looks like a checkout/payment step. request_approval before placing order or paying.',
    st.product && st.stock === 'out' && (st.variantOos ? `NOTE: OUT OF STOCK for the selected variant (${st.variantOos}). Try one other variant on this page that fits the request, else move to the next candidate.` : 'NOTE: OUT OF STOCK. Move to the next candidate; don\'t reopen this page.'),
    st.product && st.stock === 'in' && 'NOTE: in stock (Add to Cart / Buy available).',
    st.product && !st.stock && 'NOTE: stock not confirmed yet: find the buy box (Add to Cart / Buy Now vs Currently unavailable) on this page before deciding; don\'t assume out of stock.'].filter(Boolean).join('\n');
}

// A page saying its content failed to load for now ("error 503", "try again", "temporarily unavailable").
const TRANSIENT_PAGE = /\b(error|status)\s*:?\s*(5\d\d|429)\b|\b(5\d\d|429)\s+(error|service unavailable|bad gateway|too many requests)|temporarily unavailable|try again (later|in a (few|moment))|please try again|could not load|couldn't load|failed to load|something went wrong/i;

/** Full page read: elements + visible text, trimmed to a budget. @param {any} w @param {number} maxText @param {number} maxEls */
async function readPage(w, maxText, maxEls) {
  const s = await dom.snapshot(w, maxText, maxEls);
  const notes = [await stateNotes(w), s.modal && `NOTE: a dialog is open: "${s.modal}". Deal with it first.`, s.consent && 'NOTE: a cookie banner is visible.', TRANSIENT_PAGE.test(s.text || '') && 'NOTE: the page shows a temporary loading error. Retry (Retry/Try again button or reload), using wait for_text for the content, up to 3 times before reporting it as unavailable.', s.total > s.count && `(${s.total - s.count} more elements not listed — scroll to see them)`].filter(Boolean).join('\n');
  const dlg = driverFor(w).dialogs.slice(-1)[0];
  const dnote = dlg && Date.now() - dlg.at < 30000 ? `\nNOTE: the page showed a ${dlg.type}: "${dlg.message.slice(0, 160)}" (${dlg.accepted ? 'accepted' : 'dismissed'}).` : '';
  return `URL: ${s.url}\nTitle: ${s.title}\nScroll: ${s.scroll.y}/${s.scroll.max}\n${notes}${dnote}\nElements:\n${s.elements || '(none)'}\n\nVisible text:\n${s.text}`;
}
/** Compact view after a page-changing action, so the agent needn't call read_page every time. @param {any} w @param {any} _ctx */
async function pageNow(w, _ctx) {
  try { return '--- Page now ---\n' + await readPage(w, 1200, 80); } catch (e) { return `(could not read the page yet: ${/** @type {Error} */ (e).message})`; }
}

/** The agent may only send files Cairn created or downloaded, never arbitrary files from the computer. */
function sendableFile(f) {
  const path = require('path'); const fs = require('fs'); const { app } = require('electron');
  if (!f || typeof f !== 'string') return false;
  let real; try { real = fs.realpathSync(path.resolve(f)); } catch { return false; }
  const roots = [pageTools.outDir(), app.getPath('downloads'), store.get().settings.data.downloadDir].filter(Boolean)
    .map(d => { try { return fs.realpathSync(d); } catch { return path.resolve(d); } });
  return roots.some(r => { const rel = path.relative(r, real); return rel && !rel.startsWith('..') && !path.isAbsolute(rel); });
}

async function webSearch(query) { return require('../search').results(query); }

async function execute(name, args, ctx) {
  const wc = () => ctx.agentTab().webContents;
  switch (name) {
    case 'web_search': {
      ctx.step('search', `Searching the web: ${args.query}`);
      const res = (await webSearch(args.query)).slice(0, 8);
      if (!res.length) return 'No results.';
      const pages = await Promise.race([Promise.all(res.slice(0, 3).map(r => require('../search').pageText(r.url, 2500))), new Promise(r => setTimeout(() => r([]), 5500))]);
      const numbered = res.map((r, i) => ({ ...r, n: ctx.cite(r.title, r.url) }));
      ctx.sources(numbered);
      return 'Cite these as [n] right after each fact you use from them.\n\n' + numbered.map((r, i) => `[${r.n}] ${r.title}\n   ${r.url}\n   ${(pages[i] && pages[i].length > 200) ? pages[i] : r.snippet}`).join('\n\n');
    }
    case 'compare_prices': {
      const country = (args.country || store.get().settings.data.shoppingCountry || 'IN').toUpperCase();
      ctx.step('shop', `Comparing prices for "${args.product}"`);
      const res = await shopping.compare(args.product, { country, signal: ctx.signal, onProgress: (p) => ctx.step('store', p.text) });
      ctx.lastProducts = res.results;
      if (!res.results.length) return `No listings found. Store status: ${JSON.stringify(res.stores)}. Try a simpler query or web_search.`;
      ctx.emit({ type: 'products', query: args.product, items: res.results.slice(0, 8), stores: res.stores });
      return `Store status: ${res.stores.map(s => `${s.name}=${s.error ? 'error' : s.count}`).join(', ')}\nResults sorted by price (index|store|title|variant|price|mrp|rating|reviews|trust|flags|url):\n` +
        res.results.map((r, i) => `${i}|${r.store}|${r.title.slice(0, 110)}|${r.variant || ''}|${r.price}|${r.mrp || ''}|${r.rating || ''}|${r.reviews || ''}|${r.trust}|${r.flags.join('; ')}|${r.url}`).join('\n') +
        '\nProduct cards are already shown to the user. Now give a short recommendation: best trustworthy pick with price + store + link, and 1-2 alternatives.';
    }
    case 'show_products': {
      const items = (args.indices || []).map(i => ctx.lastProducts?.[i]).filter(Boolean);
      if (items.length) ctx.emit({ type: 'products', headline: args.headline, items });
      return items.length ? 'Shown.' : 'No such indices.';
    }
    case 'open_url': {
      let url = String(args.url || '').trim();
      if (!url) return 'ERROR: url is empty.';
      if (/^(javascript|data|file|chrome|devtools):/i.test(url)) return 'ERROR: only http(s) pages can be opened.';
      if (!/^https?:\/\//i.test(url)) url = 'https://' + url;
      ctx.step('nav', `Opening ${navLabel(url)}`);
      const tab = args.new_tab ? ctx.newAgentTab('about:blank') : ctx.agentTab();
      const w = tab.webContents;
      const r = await actions.navigate(w, url, { signal: ctx.signal });
      if (!r.ok) return `ERROR: could not open ${url}: ${r.error}. ${r.status >= 400 ? 'Check the URL or try another page.' : 'Do not retry the same URL more than once; try web_search or another site.'}`;
      dom.overlay(w, 'move', 40, 40, 'Cairn');
      const n = ctx.cite(w.getTitle(), w.getURL());
      return `Opened ${w.getURL()} — "${w.getTitle()}" [This page is source [${n}]]${r.consent ? ` (dismissed cookie banner: "${r.consent}")` : ''}${r.ready && !r.ready.ready ? ` (note: ${r.ready.why})` : ''}.\n` + await pageNow(w, ctx);
    }
    case 'read_page': {
      const w = wc();
      ctx.step('read', `Reading ${safeHost(w.getURL())}`);
      await actions.settle(w, { timeout: 5000, signal: ctx.signal });
      return readPage(w, 3500, 220);
    }
    case 'click':
    case 'click_text': {
      const w = wc();
      const t = name === 'click' ? await dom.target(w, args.id) : await dom.targetByText(w, args.text);
      if (t.error) return `ERROR: ${t.error}`;
      const label = t.prep.text || t.text || t.it?.label || t.prep.tag;
      const blocked = await guardFinal(ctx, label, w) || await guardDestructive(ctx, label, w);
      if (blocked) return blocked;
      ctx.step('click', `Clicking "${String(label).slice(0, 50)}"`);
      const r = await actions.click(w, t, { signal: ctx.signal });
      if (!r.ok) return `ERROR: ${r.error}${r.notes.length ? ` (${r.notes.join('; ')})` : ''}`;
      const what = name === 'click' ? `[${args.id}] "${String(label).slice(0, 80)}"` : `"${String(label).slice(0, 80)}"${t.exact ? '' : ' (closest match)'}`;
      const head = r.change ? `Clicked ${what} → ${r.change}.` : `Clicked ${what}, but NOTHING CHANGED on the page.`;
      let w2 = wc();
      if (w2 !== w) { await actions.settle(w2, { timeout: 10000, signal: ctx.signal }); r.change = `opened a new tab (${w2.getURL()}) — you are now working in it; list_tabs/switch_tab to go back`; }
      else w2 = w;
      const head2 = r.change ? `Clicked ${what} → ${r.change}.` : head;
      return `${head2}${r.notes.length ? ` Notes: ${r.notes.join('; ')}.` : ''}\n` + (r.change ? await pageNow(w2, ctx) : 'Try a different element, scroll to reveal it, or read_page to check the page.');
    }
    case 'type': {
      const w = wc();
      const t = await dom.target(w, args.id);
      if (t.error) return `ERROR: ${t.error}`;
      if (args.submit) { const blocked = await guardEnter(ctx, w); if (blocked) return blocked; }
      const secret = t.prep.sensitive || ctx.redactor?.isSecret?.(String(args.text));
      ctx.step('type', `Typing "${secret ? '••••' : String(args.text).slice(0, 40)}"`);
      const r = await actions.type(w, t, String(args.text ?? ''));
      if (!r.ok) return `ERROR: ${r.error}`;
      let out = `Typed into [${args.id}]${secret ? ' (hidden value)' : ''}${r.strategy !== 'keyboard' ? ` using ${r.strategy}` : ''}${r.notes.length ? ` — ${r.notes.join('; ')}` : ''}.`;
      if (args.submit) {
        const s2 = await actions.submit(w, t, { signal: ctx.signal });
        out += s2.change ? ` Submitted → ${s2.change}.\n${await pageNow(w, ctx)}` : ' Pressed Enter but nothing changed — find and click the submit button.';
      }
      return out;
    }
    case 'select_option': {
      const w = wc();
      const t = await dom.target(w, args.id);
      if (t.error) return `ERROR: ${t.error}`;
      const r = await dom.select(w, t.frame, t.id, String(args.option ?? ''));
      if (r.error) return `ERROR: ${r.error === 'option not found' ? `no option "${args.option}". Options: ${(r.options || []).join(' | ')}` : r.error === 'not a select' ? `[${args.id}] is not a <select>; click it to open the list, then click the option` : 'the element is gone — call read_page'}`;
      if (!r.ok) return `ERROR: the page rejected the option "${r.selected}".`;
      await actions.settle(w, { timeout: 4000, signal: ctx.signal });
      return `Selected "${r.selected}" in [${args.id}].`;
    }
    case 'scroll': {
      ctx.step('scroll', `Scrolling ${args.direction}`);
      const r = await actions.scroll(wc(), args.direction);
      if (!r.moved && !r.grew) return `Scroll ${args.direction} did nothing: already at the ${/up|top/.test(args.direction) ? 'top' : 'end'} (y=${r.y}/${r.max}). Don't scroll this way again.`;
      return `Scrolled ${args.direction}${r.container ? ` inside ${r.container}` : ''} to y=${r.y}/${r.max}${r.grew > 20 ? ' — more content loaded' : ''}. Call read_page to see it.`;
    }
    case 'press_key': {
      const k = String(args.key || '').trim();
      if (!actions.KEYS[k]) return `ERROR: unsupported key "${k}". Use one of: ${Object.keys(actions.KEYS).join(', ')}.`;
      if (k === 'Enter') { const blocked = await guardEnter(ctx, wc()); if (blocked) return blocked; }
      const w = wc(); const before = await dom.signature(w);
      actions.key(w, k);
      const eff = await actions.effect(w, before, { signal: ctx.signal });
      return `Pressed ${k}${eff.change ? ` → ${eff.change}.\n${await pageNow(w, ctx)}` : ' (no visible change).'}`;
    }
    case 'go_back': {
      const r = await actions.back(wc(), { signal: ctx.signal });
      return r.ok ? `Back at ${r.url}.\n${await pageNow(wc(), ctx)}` : `ERROR: ${r.error}.`;
    }
    case 'wait': {
      const w = wc();
      const secs = Math.min(15, Math.max(1, Number(args.seconds) || 3));
      if (args.for_text) {
        ctx.step('wait', `Waiting for "${String(args.for_text).slice(0, 40)}"`);
        const r = await dom.waitText(w, String(args.for_text), secs * 1000);
        return r.found ? `"${args.for_text}" is now on the page (after ${(r.ms / 1000).toFixed(1)}s).\n${await pageNow(w, ctx)}` : `"${args.for_text}" did not appear within ${secs}s.`;
      }
      const r = await actions.settle(w, { timeout: secs * 1000, signal: ctx.signal });
      return r.ready ? `Page is ready (settled in ${(r.ms / 1000).toFixed(1)}s).` : `Waited ${secs}s; page still busy: ${r.why}.`;
    }
    case 'list_tabs': {
      const tabs = ctx.listTabs ? ctx.listTabs() : [];
      return tabs.length ? 'Agent tabs:\n' + tabs.map((/** @type {any} */ t) => `${t.id}${t.active ? ' (current)' : ''}: ${t.title} — ${t.url}`).join('\n') : 'Only the current tab is open.';
    }
    case 'switch_tab': {
      if (!ctx.switchTab) return 'ERROR: switching tabs is not available here.';
      const ok = ctx.switchTab(Number(args.id));
      if (!ok) return `ERROR: no agent tab ${args.id}. Use list_tabs.`;
      await actions.settle(wc(), { timeout: 5000, signal: ctx.signal });
      return `Switched to tab ${args.id}: ${wc().getURL()}\n${await pageNow(wc(), ctx)}`;
    }
    case 'read_article': {
      ctx.step('read', args.url ? `Reading article in background: ${safeHost(args.url)}` : 'Reading this article');
      const a = args.url ? await pageTools.readUrl(args.url, ctx.signal) : await pageTools.getArticle(wc());
      ctx.lastArticle = a;
      return `[This page is source [${ctx.cite(a.title, a.url)}]]\nTitle: ${a.title}\nURL: ${a.url}\nLength: ${a.text.length} chars\nOpening:\n${a.text.slice(0, 2500)}`;
    }
    case 'read_aloud': {
      const text = args.source === 'last_article' ? (ctx.lastArticle ? `${ctx.lastArticle.title}.\n${ctx.lastArticle.text}` : null) : args.text;
      if (!text) return 'Nothing to read. Call read_article first.';
      ctx.step('speak', 'Reading aloud');
      ctx.emit({ type: 'speak', text: text.replace(/^##\s*/gm, ''), lang: args.language || ctx.lastArticle?.lang || '', title: ctx.lastArticle?.title });
      return 'Started reading aloud. The user can pause/stop from the player.';
    }
    case 'summarize_page': {
      ctx.step('sum', 'Summarizing the page');
      const s = await pageTools.summarize(wc(), { userText: ctx.userText });
      ctx.lastSummary = s;
      ctx.emit({ type: 'summary', ...s });
      return 'Summary shown to the user:\n' + s.markdown;
    }
    case 'make_mindmap': {
      ctx.step('map', 'Building a mind map');
      const m = await pageTools.mindmap(wc(), { userText: ctx.userText });
      ctx.openMindmap(m);
      return 'Mind map opened in a new tab.';
    }
    case 'save_pdf': {
      ctx.step('pdf', 'Creating PDF');
      let file;
      if (args.source === 'last_article' && ctx.lastArticle) file = await pageTools.htmlToPdf(pageTools.documentHtml(ctx.lastArticle.title, ctx.lastArticle.url, ctx.lastArticle.text), ctx.lastArticle.title);
      else if (args.source === 'summary' && ctx.lastSummary) file = await pageTools.htmlToPdf(pageTools.documentHtml(ctx.lastSummary.title + ' — Summary', ctx.lastSummary.url, ctx.lastSummary.markdown), ctx.lastSummary.title + '-summary');
      else file = await pageTools.savePdf(wc());
      ctx.lastFile = file; ctx.emit({ type: 'file', file, kind: 'pdf' });
      return `Saved PDF: ${file}`;
    }
    case 'screenshot': {
      ctx.step('shot', args.full ? 'Capturing full-page screenshot' : 'Capturing screenshot');
      const file = args.full ? (await pageTools.longScreenshot(wc())).file : await pageTools.visibleScreenshot(wc());
      ctx.lastFile = file; ctx.emit({ type: 'file', file, kind: 'image' });
      return `Saved screenshot: ${file}`;
    }
    case 'download_file': {
      ctx.step('down', `Downloading ${safeHost(args.url)}`);
      const file = await pageTools.downloadUrl(wc().session, args.url, args.filename);
      ctx.lastFile = file; ctx.emit({ type: 'file', file, kind: 'file' });
      return `Downloaded to ${file}`;
    }
    case 'send_to_phone': {
      const file = args.file === 'last' || !args.file ? ctx.lastFile : args.file;
      if (!file) return 'No file yet. Create one first (save_pdf / screenshot / download_file).';
      if (file !== ctx.lastFile && !sendableFile(file)) return 'That file is outside Cairn\'s Downloads folder, so it can\'t be sent. Only files Cairn saved or downloaded can be sent to the phone.';
      if (!cloud.isSignedIn()) return 'User is not signed in to Cairn account, so the phone cannot be reached. Tell them to sign in and pair their phone (Settings → Phone).';
      ctx.step('phone', `Sending to phone → ${args.folder || 'Cairn'}`);
      const r = await cloud.sendToPhone(file, args.folder);
      return r.deliveredLive ? `Sent. Phone is online and is saving it to Download/Cairn/${r.transfer.folder}.` : `Queued. The phone will save it to Download/Cairn/${r.transfer.folder} when the Cairn app connects.`;
    }
    case 'request_approval': {
      ctx.step('lock', `Waiting for your approval: ${args.title}`);
      // What you approve comes from the page itself, not only from the model: a web page could try to talk the agent
      // into describing a different amount or shop. The shop is always the real site, and the total shown on the page
      // (if found) replaces the agent's figure; a mismatch is flagged on the approval.
      const url = wc().getURL();
      const site = (() => { try { return new URL(url).hostname.replace(/^www\./, ''); } catch { return ''; } })();
      const pageTotal = await pageAmount(wc()).catch(() => '');
      const num = (x) => Number(String(x || '').replace(/[^\d.]/g, '')) || 0;
      const mismatch = !!(pageTotal && args.amount && Math.abs(num(pageTotal) - num(args.amount)) > 1);
      const merchantNote = args.merchant && site && !site.includes(String(args.merchant).toLowerCase().replace(/[^a-z0-9.]/g, '')) ? `Shop named by the agent: ${String(args.merchant).slice(0, 60)}` : '';
      const note = [mismatch ? `The agent said ${String(args.amount).slice(0, 30)}, but the page shows ${pageTotal}. Check the amount on the page before approving.` : '', merchantNote].filter(Boolean).join(' ');
      const details = { amount: String(pageTotal || args.amount || '').slice(0, 40) || undefined, merchant: (site || String(args.merchant || '')).slice(0, 120) || undefined,
        item: args.item ? String(args.item).slice(0, 300) : undefined, url: url.slice(0, 2000), ...(note ? { note: note.slice(0, 600) } : {}) };
      const res = await ctx.approve({ kind: args.kind, title: args.title, details });
      ctx.approved = res === 'approved';
      ctx.step(res === 'approved' ? 'ok' : 'stop', res === 'approved' ? 'Approved' : `Not approved (${res})`);
      return res === 'approved' ? 'APPROVED. You may now perform the single final click (place order / pay).' : `NOT APPROVED (${res}). Do not pay. Tell the user and stop.`;
    }
    case 'ask_user': {
      ctx.step('ask', 'Waiting for your reply');
      const answer = await ctx.ask(args.question);
      return `User replied: ${answer}`;
    }
    default: return `ERROR: unknown tool ${name}`;
  }
}

const safeHost = (u) => { try { return new URL(u).hostname.replace(/^www\./, ''); } catch { return u; } };

module.exports = {
  _test: { TRANSIENT_PAGE, FINAL_ACTION, CONTINUE_ACTION, STEP_ACTION, NOT_A_STEP, PAY_URL, DESTRUCTIVE }, DEFS, execute, webSearch };

/** "flipkart.com · ambrane 20000 mah power bank" / "amazon.in · search: power bank" instead of a bare host. */
function navLabel(url) {
  try {
    const u = new URL(url);
    const q = ['q', 'k', 'query', 'search_query', 'keyword'].map(k => u.searchParams.get(k)).find(Boolean);
    const slug = u.pathname.split('/').find(p => p.length > 6 && p.includes('-') && !/^(itm|p|dp|gp)$/i.test(p));
    const what = q ? 'search: ' + q.slice(0, 40) : slug ? decodeURIComponent(slug).replace(/-/g, ' ').slice(0, 42) : '';
    return safeHost(url) + (what ? ' · ' + what : '');
  } catch { return safeHost(url); }
}
