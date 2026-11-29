// Live, real-time information for Cairn Chat: web search, news, weather, markets and reading web pages.
// All sources are keyless public endpoints, so this works on a fresh server with zero setup.
import { safeGet, getJson, getText } from './net.js';

const cache = new Map();
async function cached(key, ms, fn) {
  const hit = cache.get(key);
  if (hit && hit.t > Date.now() - ms) return hit.v;
  const v = await fn();
  cache.set(key, { t: Date.now(), v });
  if (cache.size > 400) cache.delete(cache.keys().next().value);
  return v;
}

export const ent = (s) => String(s ?? '').replace(/<!\[CDATA\[([\s\S]*?)\]\]>/g, '$1').replace(/<[^>]+>/g, '').replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>')
  .replace(/&quot;/g, '"').replace(/&#39;|&apos;/g, "'").replace(/&#x([0-9a-f]+);/gi, (_m, h) => safeCp(parseInt(h, 16))).replace(/&#(\d+);/g, (_m, d) => safeCp(+d))
  .replace(/&nbsp;/g, ' ').replace(/\s+/g, ' ').trim();
const safeCp = (n) => { try { return String.fromCodePoint(n); } catch { return ''; } };
export const hostOf = (u) => { try { return new URL(u).hostname.replace(/^www\./, ''); } catch { return ''; } };

// ---------- Web search (Bing, then DuckDuckGo) ----------
function bingUrl(u) {
  u = u.replace(/&amp;/g, '&');
  const m = u.match(/[?&]u=a1([^&]+)/);
  if (m) { try { u = Buffer.from(m[1].replace(/-/g, '+').replace(/_/g, '/'), 'base64').toString('utf8'); } catch { return null; } }
  return /^https?:/.test(u) && !/bing\.com\//.test(u) ? u : null;
}
async function bing(q, cc = 'IN') {
  const html = await getText(`https://www.bing.com/search?q=${encodeURIComponent(q).replace(/%20/g, '+')}&form=QBLH&cc=${cc}&setlang=en`, 8000);
  const out = [];
  for (const it of html.match(/<li class="b_algo"[\s\S]*?<\/li>/g) || []) {
    const h = it.match(/<h2[^>]*>\s*<a[^>]+href="([^"]+)"[^>]*>([\s\S]*?)<\/a>/); if (!h) continue;
    const u = bingUrl(h[1]); if (!u || out.some(x => x.url === u)) continue;
    const p = it.match(/<p[^>]*>([\s\S]*?)<\/p>/) || it.match(/<div class="b_caption"[^>]*>([\s\S]*?)<\/div>/);
    out.push({ title: ent(h[2]), url: u, snippet: ent(p ? p[1] : '').replace(/^Web\s*/, '').slice(0, 320) });
    if (out.length >= 8) break;
  }
  return out;
}
async function ddg(q) {
  const html = await getText('https://html.duckduckgo.com/html/?q=' + encodeURIComponent(q), 6000);
  const out = [];
  const re = /<a[^>]+class="result__a"[^>]+href="([^"]+)"[^>]*>([\s\S]*?)<\/a>[\s\S]*?(?:<a[^>]+class="result__snippet"[^>]*>([\s\S]*?)<\/a>|<\/div>)/g;
  let m;
  while ((m = re.exec(html)) && out.length < 8) {
    let u = m[1].replace(/&amp;/g, '&'); const g = u.match(/uddg=([^&]+)/); if (g) u = decodeURIComponent(g[1]); if (u.startsWith('//')) u = 'https:' + u;
    if (!/^https?:/.test(u) || /duckduckgo\.com\/y\.js/.test(u) || out.some(x => x.url === u)) continue;
    out.push({ title: ent(m[2]), url: u, snippet: ent(m[3] || '').slice(0, 320) });
  }
  return out;
}
export async function webSearch(q, { country = 'IN' } = {}) {
  q = String(q || '').trim().slice(0, 300);
  if (!q) return [];
  return cached('s:' + country + ':' + q.toLowerCase(), 10 * 60_000, async () => {
    let out = await bing(q, country).catch(() => []);
    if (!out.length) out = await ddg(q).catch(() => []);
    return out.map(r => ({ ...r, site: hostOf(r.url) }));
  });
}

// ---------- News (Google News RSS) ----------
function parseRss(xml, limit = 10) {
  const out = [];
  for (const it of String(xml).match(/<item>[\s\S]*?<\/item>/g) || []) {
    const tag = (t) => { const m = it.match(new RegExp(`<${t}[^>]*>([\\s\\S]*?)<\\/${t}>`)); return m ? ent(m[1]) : ''; };
    let title = tag('title'); const source = tag('source');
    if (source && title.endsWith(' - ' + source)) title = title.slice(0, -(source.length + 3));
    const pub = Date.parse(tag('pubDate')) || 0;
    out.push({ title, url: tag('link'), source, published: pub ? new Date(pub).toISOString() : null });
    if (out.length >= limit) break;
  }
  return out;
}
const NEWS_LOCALES = { IN: 'hl=en-IN&gl=IN&ceid=IN:en', US: 'hl=en-US&gl=US&ceid=US:en', GB: 'hl=en-GB&gl=GB&ceid=GB:en', HI: 'hl=hi&gl=IN&ceid=IN:hi' };
export const TOPICS = { top: '', india: 'India', world: 'world news', business: 'business economy markets', technology: 'technology AI gadgets', sports: 'sports cricket', entertainment: 'entertainment bollywood', science: 'science space', health: 'health' };
export async function news({ query = '', topic = '', locale = 'IN', limit = 8 } = {}) {
  const loc = NEWS_LOCALES[locale] || NEWS_LOCALES.IN;
  const q = String(query || TOPICS[topic] || '').trim().slice(0, 200);
  const url = q ? `https://news.google.com/rss/search?q=${encodeURIComponent(q + ' when:2d')}&${loc}` : `https://news.google.com/rss?${loc}`;
  return cached('n:' + url, 8 * 60_000, async () => parseRss(await getText(url, 8000), Math.min(15, limit)));
}
/** Live "what's happening" cards for the chat home screen. */
export async function trending(locale = 'IN') {
  return cached('trend:' + locale, 10 * 60_000, async () => {
    const pick = ['top', 'india', 'technology', 'business', 'sports', 'entertainment'];
    const lists = await Promise.all(pick.map(t => news({ topic: t === 'top' ? '' : t, locale, limit: 4 }).catch(() => [])));
    const seen = new Set(); const out = [];
    lists.forEach((l, i) => l.slice(0, i === 0 ? 3 : 2).forEach(n => { const k = n.title.toLowerCase().slice(0, 60); if (!seen.has(k) && n.title) { seen.add(k); out.push({ ...n, topic: pick[i] }); } }));
    return out.slice(0, 12);
  });
}

// ---------- Weather (Open-Meteo) ----------
const WMO = { 0: 'Clear sky', 1: 'Mainly clear', 2: 'Partly cloudy', 3: 'Overcast', 45: 'Fog', 48: 'Rime fog', 51: 'Light drizzle', 53: 'Drizzle', 55: 'Dense drizzle', 61: 'Light rain', 63: 'Rain', 65: 'Heavy rain',
  66: 'Freezing rain', 67: 'Heavy freezing rain', 71: 'Light snow', 73: 'Snow', 75: 'Heavy snow', 77: 'Snow grains', 80: 'Rain showers', 81: 'Heavy showers', 82: 'Violent showers', 85: 'Snow showers', 86: 'Heavy snow showers', 95: 'Thunderstorm', 96: 'Thunderstorm with hail', 99: 'Severe thunderstorm with hail' };
export async function weather(location) {
  const name = String(location || '').trim().slice(0, 100);
  if (!name) throw new Error('Which place?');
  return cached('w:' + name.toLowerCase(), 10 * 60_000, async () => {
    const g = await getJson(`https://geocoding-api.open-meteo.com/v1/search?name=${encodeURIComponent(name.split(',')[0])}&count=5&language=en`);
    const list = g.results || [];
    const want = name.toLowerCase();
    const place = list.find(p => want.includes(String(p.country || '').toLowerCase()) || want.includes(String(p.admin1 || '').toLowerCase())) || list[0];
    if (!place) throw new Error(`Couldn't find a place called "${name}"`);
    const w = await getJson(`https://api.open-meteo.com/v1/forecast?latitude=${place.latitude}&longitude=${place.longitude}&timezone=auto&forecast_days=4`
      + '&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,precipitation,is_day'
      + '&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset&hourly=us_aqi&past_days=0');
    const c = w.current || {}; const d = w.daily || {};
    return {
      place: [place.name, place.admin1, place.country].filter(Boolean).join(', '), timezone: w.timezone, time: c.time,
      now: { tempC: c.temperature_2m, feelsC: c.apparent_temperature, humidity: c.relative_humidity_2m, windKmh: c.wind_speed_10m, precipMm: c.precipitation, sky: WMO[c.weather_code] || 'Unknown', day: !!c.is_day },
      days: (d.time || []).map((t, i) => ({ date: t, sky: WMO[d.weather_code[i]] || '', maxC: d.temperature_2m_max[i], minC: d.temperature_2m_min[i], rainChance: d.precipitation_probability_max?.[i], sunrise: d.sunrise?.[i]?.slice(11), sunset: d.sunset?.[i]?.slice(11) })),
      source: 'Open-Meteo',
    };
  });
}

// ---------- Markets (Yahoo Finance for stocks/indices/FX, CoinGecko for crypto) ----------
const CRYPTO = /^(btc|bitcoin|eth|ethereum|sol|solana|doge|dogecoin|xrp|ripple|bnb|ada|cardano|usdt|tether|matic|polygon|ton|toncoin|trx|tron|shib|shiba|ltc|litecoin|dot|polkadot|avax|link)$/i;
const INDEX = { nifty: '^NSEI', 'nifty 50': '^NSEI', nifty50: '^NSEI', sensex: '^BSESN', 'bank nifty': '^NSEBANK', banknifty: '^NSEBANK', 'dow': '^DJI', 'dow jones': '^DJI', 'nasdaq': '^IXIC', 's&p 500': '^GSPC', 'sp500': '^GSPC', gold: 'GC=F', silver: 'SI=F', 'crude oil': 'CL=F', 'usd inr': 'INR=X', 'usdinr': 'INR=X', 'dollar': 'INR=X' };
export async function market(query) {
  const q = String(query || '').trim().slice(0, 60);
  if (!q) throw new Error('Which stock, index or coin?');
  return cached('m:' + q.toLowerCase(), 60_000, async () => {
    if (CRYPTO.test(q) || /coin|crypto/i.test(q)) {
      const s = await getJson(`https://api.coingecko.com/api/v3/search?query=${encodeURIComponent(q.replace(/\s*(coin|crypto|price)\s*/gi, ' ').trim())}`);
      const coin = s.coins?.[0]; if (!coin) throw new Error(`No coin found for "${q}"`);
      const p = await getJson(`https://api.coingecko.com/api/v3/simple/price?ids=${coin.id}&vs_currencies=inr,usd&include_24hr_change=true&include_last_updated_at=true`);
      const v = p[coin.id] || {};
      return { kind: 'crypto', name: coin.name, symbol: coin.symbol, priceInr: v.inr, priceUsd: v.usd, change24hPct: v.usd_24h_change != null ? +v.usd_24h_change.toFixed(2) : null, updated: v.last_updated_at ? new Date(v.last_updated_at * 1000).toISOString() : null, source: 'CoinGecko' };
    }
    let symbol = INDEX[q.toLowerCase()];
    let name = '';
    if (!symbol) {
      if (/^[A-Z^][A-Z0-9.^=-]{0,14}$/.test(q) && /[.^=]/.test(q)) symbol = q;
      else {
        const s = await getJson(`https://query1.finance.yahoo.com/v1/finance/search?q=${encodeURIComponent(q)}&quotesCount=6&newsCount=0`);
        const qs = (s.quotes || []).filter(x => x.symbol && ['EQUITY', 'ETF', 'INDEX', 'MUTUALFUND', 'CURRENCY', 'FUTURE', 'CRYPTOCURRENCY'].includes(x.quoteType));
        const best = qs.find(x => /\.(NS|BO)$/.test(x.symbol)) && !/\b(us|usa|nasdaq|nyse)\b/i.test(q) ? qs.find(x => /\.(NS|BO)$/.test(x.symbol)) : qs[0];
        if (!best) throw new Error(`No market symbol found for "${q}"`);
        symbol = best.symbol; name = best.longname || best.shortname || '';
      }
    }
    const c = await getJson(`https://query1.finance.yahoo.com/v8/finance/chart/${encodeURIComponent(symbol)}?range=5d&interval=1d`);
    const r = c.chart?.result?.[0]; if (!r) throw new Error(`No price for ${symbol}`);
    const m = r.meta || {};
    const closes = (r.indicators?.quote?.[0]?.close || []).filter(x => x != null);
    const prev = m.chartPreviousClose ?? m.previousClose ?? closes[closes.length - 2];
    const price = m.regularMarketPrice ?? closes[closes.length - 1];
    return { kind: 'market', symbol, name: name || m.longName || m.shortName || symbol, exchange: m.fullExchangeName || m.exchangeName, currency: m.currency, price,
      previousClose: prev, changePct: price && prev ? +(((price - prev) / prev) * 100).toFixed(2) : null, dayHigh: m.regularMarketDayHigh, dayLow: m.regularMarketDayLow,
      updated: m.regularMarketTime ? new Date(m.regularMarketTime * 1000).toISOString() : null, last5Closes: closes.slice(-5).map(x => +x.toFixed(2)), source: 'Yahoo Finance' };
  });
}

// ---------- Reading a page ----------
export function htmlToText(html, max = 12000) {
  let h = String(html).slice(0, 1_500_000);
  const title = ent((h.match(/<title[^>]*>([\s\S]*?)<\/title>/i) || [])[1] || '');
  const desc = ent((h.match(/<meta[^>]+(?:name|property)=["'](?:og:)?description["'][^>]+content=["']([^"']*)["']/i) || [])[1] || '');
  h = h.replace(/<(script|style|noscript|svg|template|iframe|nav|footer|form|aside|button|select)[^>]*>[\s\S]*?<\/\1>/gi, ' ').replace(/<!--[\s\S]*?-->/g, ' ');
  const main = h.match(/<(article|main)[^>]*>([\s\S]*?)<\/\1>/i);
  if (main && main[2].length > 1500) h = main[2];
  const text = h.replace(/<(br|p|li|h[1-6]|div|tr|section|blockquote|pre)[^>]*>/gi, '\n').replace(/<\/(td|th)>/gi, ' | ')
    .replace(/<[^>]+>/g, ' ').split('\n').map(l => ent(l)).filter(l => l.length > 1).join('\n').replace(/\n{3,}/g, '\n\n');
  return { title, description: desc, text: text.slice(0, max), truncated: text.length > max };
}
export async function readPage(url, max = 12000) {
  const r = await safeGet(url, { timeout: 10_000, maxBytes: 3_000_000, headers: { Accept: 'text/html,application/xhtml+xml,text/plain,application/pdf;q=0.9,*/*;q=0.5' } });
  if (r.status >= 400) throw Object.assign(new Error(`The page answered ${r.status}`), { status: r.status });
  const ct = String(r.headers['content-type'] || '');
  if (/pdf/i.test(ct) || r.body.subarray(0, 5).toString() === '%PDF-') {
    const { pdfText } = await import('./files.js');
    const t = await pdfText(r.body);
    return { url: r.url, title: hostOf(r.url) + ' (PDF)', text: t.slice(0, max), truncated: t.length > max };
  }
  if (/json/i.test(ct)) { const t = r.body.toString('utf8'); return { url: r.url, title: hostOf(r.url), text: t.slice(0, max), truncated: t.length > max }; }
  if (!/html|text|xml/i.test(ct) && ct) throw new Error(`This link is a ${ct.split(';')[0]} file, not a page Cairn can read`);
  return { url: r.url, ...htmlToText(r.body.toString('utf8'), max) };
}

/** Wikipedia summary, a fast and reliable source for "who/what is" questions. */
export async function wiki(title, lang = 'en') {
  const j = await getJson(`https://${lang === 'hi' ? 'hi' : 'en'}.wikipedia.org/api/rest_v1/page/summary/${encodeURIComponent(String(title).replace(/ /g, '_'))}`);
  return { title: j.title, extract: j.extract, url: j.content_urls?.desktop?.page };
}
