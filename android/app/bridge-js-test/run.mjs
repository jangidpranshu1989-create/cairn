// Runs the Cairn browser bridge's injected JavaScript (READ, TYPE, QUIET from WebBridge.kt) in real headless Chromium
// against small test pages. Usage: node run.mjs  (needs playwright-core and a Chromium; set CHROME=/path/to/chrome)
import { readFileSync } from 'node:fs';
import { chromium } from 'playwright-core';

const src = readFileSync(new URL('../src/main/java/app/cairn/browser/service/WebBridge.kt', import.meta.url), 'utf8');
function kconst(name) {
  const start = src.indexOf(`private const val ${name} = `); if (start < 0) throw new Error('no ' + name);
  let i = start + `private const val ${name} = `.length, out = '';
  for (;;) {
    while (/\s|\+/.test(src[i])) i++;
    if (src[i] !== '"') break;
    i++; let lit = '';
    while (src[i] !== '"') { if (src[i] === '\\') { const c = src[i + 1]; lit += c === 'n' ? '\n' : c === 't' ? '\t' : c; i += 2; } else lit += src[i++]; }
    i++; out += lit;
    let j = i; while (/[ \t]/.test(src[j])) j++; if (src[j] !== '+') break;
    // skip comment lines between concatenations
    i = j + 1; while (true) { while (/\s/.test(src[i])) i++; if (src.startsWith('//', i)) i = src.indexOf('\n', i); else break; }
  }
  return out;
}
const READ = kconst('READ'), TYPE = kconst('TYPE'), QUIET = kconst('QUIET');
let fails = 0; const ok = (c, m) => { console.log((c ? 'PASS ' : 'FAIL ') + m); if (!c) fails++; };

const browser = await chromium.launch({ executablePath: process.env.CHROME });
const page = await browser.newPage();
const read = async () => JSON.parse(await page.evaluate(READ));

await page.setContent(`<main><h1>Blinkit</h1><p>Amul Taaza 500ml ₹34</p><button>Add to cart</button><a href="https://blinkit.com/cart">Cart</a></main>`);
let r = await read();
ok(!r.signals.login && !r.signals.otp && !r.signals.captcha && !r.signals.payment, 'plain product page has no signals');
ok(r.buttons.includes('Add to cart'), 'buttons listed: ' + JSON.stringify(r.buttons));

await page.setContent(`<form><label for=m>Mobile number</label><input id=m name=phone><input type=password name=pw placeholder=Password><button>Log in</button></form>`);
r = await read(); ok(r.signals.login, 'login page detected');
ok(r.fields.some(f => f.secret && f.type === 'password') && r.fields.some(f => f.label === 'm' || f.label === 'phone'), 'fields listed with secret flag: ' + JSON.stringify(r.fields));

await page.setContent(`<div>Enter the OTP sent to +91 98xxxx</div><input autocomplete="one-time-code" inputmode=numeric>`);
r = await read(); ok(r.signals.otp && !r.signals.login, 'otp page detected');

await page.setContent(`<div class="g-recaptcha"></div><p>Please verify you are human</p>`);
r = await read(); ok(r.signals.captcha, 'captcha detected');

await page.setContent(`<h2>Checkout</h2><input autocomplete="cc-number" placeholder="Card number"><button>Pay now</button>`);
r = await read(); ok(r.signals.payment, 'payment page detected');

// TYPE fills by label and fires input events (React-style value setter).
await page.setContent(`<label for=q>Search products</label><input id=q><div id=out></div><script>q.addEventListener('input',()=>out.textContent='typed:'+q.value)</script>`);
const t = await page.evaluate(`${TYPE}("search products","amul milk",false)`);
ok(t === 'typed' && (await page.textContent('#out')) === 'typed:amul milk', 'TYPE fills the labelled field and fires input');

// QUIET: reports each burst of mutations, then stops when the page is idle.
await page.setContent(`<div id=box></div>`);
await page.evaluate(() => { window.__hits = []; window.__cairnQuiet = { mutated: t => window.__hits.push([t, performance.now()]) }; });
ok((await page.evaluate(`${QUIET}("tok1")`)) === 'ok', 'QUIET starts');
await page.evaluate(() => new Promise(res => { let n = 0; const iv = setInterval(() => { box.append(document.createElement('p')); if (++n === 5) { clearInterval(iv); res(); } }, 60); }));
await page.evaluate(() => new Promise(r => setTimeout(r, 200)));
const hits = await page.evaluate(() => window.__hits);
ok(hits.length >= 3 && hits.length <= 5 && hits.every(h => h[0] === 'tok1'), `one event per burst with token (${hits.length} for 5 bursts)`);
await page.evaluate(() => { box.textContent = 'x'; box.textContent = 'y'; box.setAttribute('a', '1'); });
await page.evaluate(() => new Promise(r => setTimeout(r, 50)));
ok((await page.evaluate(() => window.__hits.length)) === hits.length + 1, 'synchronous changes coalesce into one event');
ok((await page.evaluate(`${QUIET}("tok2")`)) === 'ok', 'restart disconnects the old observer');
await page.evaluate(() => { box.textContent = 'z'; });
await page.evaluate(() => new Promise(r => setTimeout(r, 50)));
const last = await page.evaluate(() => window.__hits.slice(-1)[0][0]);
ok(last === 'tok2' && (await page.evaluate(() => window.__hits.filter(h => h[0] === 'tok1').length)) === hits.length + 1, 'old token stops firing after restart');
await page.setContent(`<p>no bridge</p>`); await page.evaluate(() => { delete window.__cairnQuiet; });
ok((await page.evaluate(`${QUIET}("t")`)) === 'no', 'QUIET says no when the bridge object is missing');

await browser.close();
console.log(fails ? `${fails} FAILED` : 'ALL PASSED'); process.exit(fails ? 1 : 0);
