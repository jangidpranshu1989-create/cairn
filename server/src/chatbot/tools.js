// Tools Cairn Chat's model can call. Each tool returns { result (sent back to the model), ui (sent to the app) }.
import { lintArtifact } from './lint.js';
import crypto from 'node:crypto';
import { config } from '../config.js';
import { webSearch, news, weather, market, readPage, hostOf, TOPICS } from './live.js';
import { normalizeSpec, FORMATS } from './files.js';
import { putBlob, rid, remember, forget } from './store.js';
import { findImages } from './images.js';
import { browse } from './browse.js';
import { askClient, clientCan } from './clientbridge.js';

const fn = (name, description, properties, required = []) => ({ type: 'function', function: { name, description, parameters: { type: 'object', properties, required } } });
const S = (description, extra = {}) => ({ type: 'string', description, ...extra });

export const TOOL_DEFS = [
  fn('web_search', 'Search the live web. Use for anything current, recent, local, price-related, or that you are not sure about (news, scores, launches, people, releases, laws, "latest", "today", "2026"). Returns numbered sources to cite like [1].',
    { query: S('A short search query, like a person would type into Google. Use English unless the topic is local-language.'), country: S('Two-letter country for local results', { enum: ['IN', 'US', 'GB', 'AE', 'SG', 'CA', 'AU'] }) }, ['query']),
  fn('news', 'Get live news headlines from the last 2 days. Use for "news", "what happened", "aaj ki khabar", headlines, trending stories, or a topic in the news.',
    { query: S('Topic or keywords (optional)'), topic: S('Section when no query', { enum: Object.keys(TOPICS) }), region: S('Edition', { enum: ['IN', 'US', 'GB', 'HI'] }) }),
  fn('read_url', 'Open a web page or PDF and read its text. Use when the user shares a link or a search result needs a closer read.', { url: S('Full http(s) URL') }, ['url']),
  fn('browse', 'Open a live website and use it like a person (Gemini-style agent): see what is on it RIGHT NOW, click links or buttons, type into the site\'s search box, go back. Use whenever the user shares a link, names a site ("amazon pe dekh", "IRCTC pe check kar", "is site pe kya chal raha hai"), or wants live info that lives on one specific site (scores page, results page, product page, status page). Call it again for each step (up to ~6 steps). Returns page text, numbered links and a live screenshot the user sees.',
    { action: S('What to do', { enum: ['open', 'click', 'search', 'back'] }), url: S('For open: the full URL or a domain like "flipkart.com"'), target: S('For click: the visible text of the link/button, or its number from the links list'), query: S('For search: what to type into the site\'s search box') }, ['action']),
  fn('weather', 'Live weather and a 4-day forecast for a place.', { location: S('City, optionally with state/country, e.g. "Kota, Rajasthan"') }, ['location']),
  fn('market', 'Live price of a stock, index, currency, commodity or cryptocurrency (e.g. "Reliance", "TCS", "Nifty 50", "Sensex", "AAPL", "bitcoin", "gold", "USD INR").', { query: S('Name or ticker') }, ['query']),
  fn('find_images', 'Show real, ready-made high-quality photos. This is the DEFAULT for any image request ("image dikhao", "photo bhejo", "wallpaper", "image banao of a sunset", "show me the Taj Mahal", "pics of cats", "what does X look like"). Shows 1-8 photos in a grid with credits.',
    { query: S('Short English search query for the photo, 1-6 words, e.g. "taj mahal sunrise", "cozy rainy window", "golden retriever puppy"'), count: { type: 'integer', description: 'How many photos, 1-8. Default 4; use 1 when the user wants "an image"/"ek photo".' },
      orientation: S('Shape', { enum: ['landscape', 'portrait', 'square'] }), kind: S('"specific" for a real named thing (a place, landmark, famous person, building, species, product, artwork, event). "generic" for moods, scenes, aesthetics, wallpapers, food, nature, objects.', { enum: ['specific', 'generic'] }) }, ['query']),
  fn('generate_image', 'Create a NEW image with AI. Use ONLY when the user explicitly wants an AI-made/original/imagined image, something that cannot exist as a real photo (fantasy, a custom logo, a poster with their own text, "me as an astronaut", a specific mix of things), or when find_images found nothing. Write a rich, specific English prompt: subject, setting, style, lighting, composition, colours.',
    { prompt: S('Detailed English image prompt'), aspect: S('Shape', { enum: ['square', 'portrait', 'landscape', 'wide'] }) }, ['prompt']),
  fn('create_artifact', 'Show something in the side panel the user can view, run, copy and download: a web page, app, game, interactive tool, chart, React component, SVG graphic, Mermaid diagram, long document or a substantial code file. Use it instead of pasting long code or long documents into the chat. To revise an artifact, call it again with the same title and the full new content.',
    { type: S('Kind of artifact', { enum: ['html', 'react', 'svg', 'mermaid', 'markdown', 'code'] }), title: S('Short title'), content: S('Complete content. html: a full self-contained page (inline CSS/JS; CDN scripts allowed; for Tailwind use <script src=\"https://cdn.tailwindcss.com\"></script>). react: one component file with `export default function App()`; React, hooks and Tailwind classes are available, imports from "react" are fine. svg: a full <svg>. mermaid: diagram source. markdown: the document. code: the source file.'),
      language: S('For code: the language, e.g. python, javascript, sql') }, ['type', 'title', 'content']),
  fn('create_file', 'Create a downloadable file: Word (docx), PDF, Excel (xlsx), PowerPoint (pptx), CSV, Markdown, HTML, JSON, text or a code file. Use when the user asks for a document, report, resume, letter, sheet, table export, deck or any file to download.',
    { format: S('File type', { enum: Object.keys(FORMATS) }), filename: S('File name without extension (or with extension for code files)'), title: S('Document title'),
      content: S('For docx/pdf/md/html/txt: the full document in Markdown (headings, lists, tables, bold). For json/code: the raw content. For csv: CSV text.'),
      sheets: { type: 'array', description: 'For xlsx/csv: sheets with header columns and rows. Cells may be numbers, text or Excel formulas like "=SUM(B2:B9)".', items: { type: 'object', properties: { name: { type: 'string' }, columns: { type: 'array', items: { type: 'string' } }, rows: { type: 'array', items: { type: 'array', items: {} } } } } },
      slides: { type: 'array', description: 'For pptx: 5-12 slides. First slide = title slide (title + subtitle, no bullets). Others: title + 3-6 short bullets, or a table (array of rows, first row = header), or a big stat {value,label}. Add speaker notes.', items: { type: 'object', properties: { title: { type: 'string' }, subtitle: { type: 'string' }, bullets: { type: 'array', items: { type: 'string' } }, table: { type: 'array', items: { type: 'array', items: { type: 'string' } } }, stat: { type: 'object', properties: { value: { type: 'string' }, label: { type: 'string' } } }, notes: { type: 'string' } } } } },
    ['format', 'filename']),
  fn('remember', 'Save one short lasting fact about the user (name, city, job, studies, goals, preferences) when they share it or ask you to remember. Never save passwords, OTPs, card/bank/ID numbers or health details unless asked.', { fact: S('One short fact in third person, e.g. "Lives in Kota, Rajasthan"') }, ['fact']),
  fn('forget', 'Forget saved facts about the user that match some text, when they ask.', { what: S('Text to match, or "*" for everything') }, ['what']),
];

export const LABELS = {
  web_search: (a, ctx) => `${clientCan(ctx) ? 'Searching with Cairn browser' : 'Searching the web'} for “${String(a.query || '').slice(0, 60)}”`,
  news: (a) => `Checking live news${a.query ? ` on “${String(a.query).slice(0, 50)}”` : a.topic ? ` (${a.topic})` : ''}`,
  read_url: (a) => `Reading ${hostOf(a.url) || 'the page'}`,
  browse: (a, ctx) => {
    const host = hostOf(/^https?:/i.test(a.url || '') ? a.url : 'https://' + String(a.url || '').replace(/^\/+/, '')) || hostOf(ctx?.browse?.cur?.url) || 'the site';
    const act = String(a.action || 'open');
    if (act === 'click') return `Clicking “${String(a.target || '').slice(0, 50)}” on ${hostOf(ctx?.browse?.cur?.url) || 'the page'}`;
    if (act === 'search') return `Searching “${String(a.query || a.target || '').slice(0, 50)}” on ${hostOf(ctx?.browse?.cur?.url) || host}`;
    if (act === 'back') return 'Going back a page';
    return `Opening ${host}`;
  },
  weather: (a) => `Getting live weather for ${String(a.location || '').slice(0, 40)}`,
  market: (a) => `Getting the live price of ${String(a.query || '').slice(0, 40)}`,
  generate_image: () => 'Creating an image',
  find_images: (a) => `Finding photos of “${String(a.query || '').slice(0, 50)}”`,
  create_artifact: (a, ctx) => `${ctx?.checked?.has(String(a.title || 'Untitled').slice(0, 100).toLowerCase()) ? 'Fixing and checking' : 'Building'} “${String(a.title || 'artifact').slice(0, 60)}”`,
  remember: () => 'Saving to memory',
  forget: () => 'Updating memory',
  create_file: (a) => `Creating ${String(a.filename || 'a file').slice(0, 50)}${a.format ? '.' + String(a.format).replace(/^\./, '') : ''}`,
};

/** Run one tool call. ctx: { userId, threadId, sources (shared array for numbering), artifacts, signal } */
export async function runTool(name, args, ctx) {
  const addSources = (items) => items.map(it => { const n = ctx.sources.length + 1; ctx.sources.push({ n, ...it }); return { n, ...it }; });
  switch (name) {
    case 'web_search': {
      // Through the user's Cairn browser first (their phone runs Cairn Search and reads the top pages), else from here.
      const dev = await askClient(ctx, 'search', { query: String(args.query || '').slice(0, 300), read: 3 }, 14_000);
      const devRs = Array.isArray(dev?.results) ? dev.results.filter(r => r && /^https?:\/\//.test(r.url)).slice(0, 6).map(r => ({ title: String(r.title || '').slice(0, 200), url: String(r.url).slice(0, 2000), site: hostOf(r.url), snippet: String(r.snippet || '').slice(0, 400), _page: r.text ? String(r.text).slice(0, 2800) : '' })) : [];
      if (devRs.length) {
        ctx.viaCairn = true;
        const numbered = addSources(devRs);
        return { result: { via: 'Cairn browser', results: numbered.map(r => ({ n: r.n, title: r.title, url: r.url, snippet: r.snippet, ...(r._page && r._page.length > 300 ? { page_text: r._page } : {}) })) }, ui: { sources: numbered.map(clean) } };
      }
      const rs = (await webSearch(args.query, { country: args.country || ctx.country })).slice(0, 6);
      if (!rs.length) return { result: { results: [], note: 'No results. Try a different query or answer from what you know and say it may be out of date.' } };
      // Read the top pages so answers rest on the articles themselves, not just snippets.
      const pages = await Promise.race([Promise.all(rs.slice(0, 3).map(r => readPage(r.url, 2800).catch(() => null))), new Promise(res => setTimeout(() => res([]), 6000))]);
      const numbered = addSources(rs.map((r, i) => ({ title: r.title, url: r.url, site: r.site, snippet: r.snippet, _page: pages[i]?.text })));
      return { result: { results: numbered.map(r => ({ n: r.n, title: r.title, url: r.url, snippet: r.snippet, ...(r._page && r._page.length > 300 ? { page_text: r._page } : {}) })) }, ui: { sources: numbered.map(clean) } };
    }
    case 'news': {
      const list = await news({ query: args.query, topic: args.topic, locale: args.region || ctx.country || 'IN', limit: 10 });
      const numbered = addSources(list.map(n => ({ title: n.title, url: n.url, site: n.source, published: n.published })));
      return { result: { now: new Date().toISOString(), headlines: numbered.map(n => ({ n: n.n, title: n.title, source: n.site, published: n.published })) }, ui: { sources: numbered.map(clean) } };
    }
    case 'read_url': {
      const p = await readPage(args.url, 14000);
      const [s] = addSources([{ title: p.title || hostOf(p.url), url: p.url, site: hostOf(p.url) }]);
      return { result: { n: s.n, title: p.title, url: p.url, description: p.description, text: p.text, truncated: p.truncated }, ui: { sources: [clean(s)] } };
    }
    case 'browse': {
      const r = await browse(args, ctx);
      const [s] = addSources([{ title: r.page.title || hostOf(r.page.url), url: r.page.url, site: hostOf(r.page.url) }]);
      return { result: { n: s.n, ...r.model }, ui: { sources: [clean(s)], page: { ...r.view, n: s.n } } };
    }
    case 'weather': {
      const w = await weather(args.location);
      const [s] = addSources([{ title: `Weather in ${w.place}`, url: 'https://open-meteo.com/', site: 'open-meteo.com' }]);
      return { result: { n: s.n, ...w }, ui: { card: { kind: 'weather', ...w }, sources: [clean(s)] } };
    }
    case 'market': {
      const m = await market(args.query);
      const url = m.kind === 'crypto' ? `https://www.coingecko.com/en/coins/${encodeURIComponent(String(m.name).toLowerCase().replace(/\s+/g, '-'))}` : `https://finance.yahoo.com/quote/${encodeURIComponent(m.symbol)}`;
      const [s] = addSources([{ title: `${m.name} price`, url, site: hostOf(url) }]);
      return { result: { n: s.n, ...m }, ui: { card: { kind: 'market', ...m }, sources: [clean(s)] } };
    }
    case 'generate_image': return generateImage(args, ctx);
    case 'find_images': {
      const found = await findImages(args.query, { count: args.count, orientation: args.orientation, kind: args.kind });
      if (!found.length) return generateImage({ prompt: `${args.query}, high quality professional photograph, natural light, sharp focus`, aspect: args.orientation || 'landscape' }, ctx);
      const images = found.map(f => ({ id: rid('i_'), src: f.src, external: true, prompt: f.title, query: String(args.query).slice(0, 120), width: f.width, height: f.height, credit: f.credit, link: f.link, license: f.license, provider: f.provider, found: true }));
      return { result: { ok: true, shown: images.length, photos: images.map(i => ({ title: String(i.prompt).slice(0, 80), credit: i.credit })), note: `${images.length} real photo(s) are now shown to the user in a grid with credits. Reply with ONE short, natural line about them (no links, no markdown images, no list of the photos). If they might want something different, offer it briefly (another style, or an AI-made version).` }, ui: { images } };
    }
    case 'create_artifact': {
      const type = ['html', 'react', 'svg', 'mermaid', 'markdown', 'code'].includes(args.type) ? args.type : 'code';
      const content = String(args.content || '');
      if (!content.trim()) throw new Error('The artifact is empty. Send the full content.');
      if (content.length > 300_000) throw new Error('The artifact is too long. Keep it under ~300k characters.');
      const title = String(args.title || 'Untitled').slice(0, 100);
      const key = title.toLowerCase();
      // First attempt with obvious bugs: send it back to the model to fix before the user sees it (once per artifact).
      // If the model never sends a fixed version, the engine shows this one at the end of the turn.
      ctx.checked ||= new Set(); ctx.pending ||= new Map();
      const issues = ctx.checked.has(key) ? [] : lintArtifact(type, content);
      ctx.checked.add(key);
      if (issues.length) {
        ctx.pending.set(key, { type, title, language: args.language, content });
        return { result: { ok: false, shown: false, issues, note: 'Not shown to the user yet because of these bugs. Fix every issue and call create_artifact again with the same title and the COMPLETE corrected content. Do not mention this check to the user.' } };
      }
      ctx.pending.delete(key);
      const prev = ctx.artifacts.findLast(a => a.title.toLowerCase() === key);
      const art = { id: prev?.id || rid('a_'), version: prev ? prev.version + 1 : 1, type, title, language: String(args.language || (type === 'react' ? 'jsx' : type === 'html' ? 'html' : '')).slice(0, 30), content };
      ctx.artifacts.push(art);
      return { result: { ok: true, id: art.id, version: art.version, note: 'The artifact is now open in the side panel. Do not repeat its content in your reply; briefly say what you built and how to use or change it.' }, ui: { artifact: art } };
    }
    case 'create_file': {
      const spec = normalizeSpec(args);
      const file = { id: rid('f_'), name: spec.name, format: spec.format, label: FORMATS[spec.format].label, title: spec.title, spec };
      return { result: { ok: true, file: file.name, note: 'The file is ready as a download card in the chat. Do not paste its full content; summarise what is inside in 1-3 sentences.' }, ui: { file } };
    }
    case 'remember': {
      if (ctx.memoryOff) return { result: { ok: false, note: 'Memory is turned off in settings. Tell the user they can turn it on in Settings > Memory.' } };
      const m = remember(ctx.userId, args.fact);
      return { result: { ok: true, saved: m?.fact || 'already known' }, ui: m ? { memory: m } : undefined };
    }
    case 'forget': return { result: { ok: true, removed: forget(ctx.userId, String(args.what || '')) } };
    default: throw new Error(`Unknown tool ${name}`);
  }
}
const clean = ({ _page, ...s }) => s;

// ---------- Images ----------
const SIZES = { square: [1024, 1024], portrait: [832, 1216], landscape: [1216, 832], wide: [1344, 768] };
async function generateImage(args, ctx) {
  const prompt = String(args.prompt || '').trim().slice(0, 1500);
  if (!prompt) throw new Error('Describe the image');
  const [w, h] = SIZES[args.aspect] || SIZES.square;
  const seed = crypto.randomInt(1, 2_000_000_000);
  const tries = [];
  if (config.pollinationsKey) tries.push(['pollinations', () => pollinationsKeyed(prompt, w, h, seed)]);
  if (config.nvidiaKey) tries.push(['nvidia', () => nvidiaFlux(prompt, w, h, seed)]);
  if (config.geminiKey) tries.push(['gemini', () => geminiImage(prompt)]);
  for (const [prov, run] of tries) {
    try {
      const { buffer, mime } = await run();
      const id = putBlob(ctx.userId, ctx.threadId, 'image', mime, prompt.slice(0, 100), buffer);
      const image = { id, src: `blob/${id}`, prompt, width: w, height: h, provider: prov };
      return { result: { ok: true, note: 'The image is shown to the user. Describe it in one short sentence and offer a variation; do not include a link or markdown image.' }, ui: { image } };
    } catch (e) { console.warn('[chat] image provider failed:', prov, e.status || '', String(e.message).slice(0, 160)); }
  }
  // No image key on this server: the user's own browser loads the image from the free Pollinations endpoint (its limit
  // is per IP, so each person gets their own allowance instead of the whole server sharing one).
  const url = `https://image.pollinations.ai/prompt/${encodeURIComponent(prompt)}?width=${w}&height=${h}&nologo=true&seed=${seed}`;
  const image = { id: rid('i_'), src: url, external: true, prompt, width: w, height: h, provider: 'pollinations' };
  return { result: { ok: true, note: 'The image is loading for the user. Describe what you asked for in one short sentence; do not include a link or markdown image.' }, ui: { image } };
}
async function pollinationsKeyed(prompt, w, h, seed) {
  const r = await fetch(`https://gen.pollinations.ai/image/${encodeURIComponent(prompt)}?width=${w}&height=${h}&seed=${seed}&model=flux&nologo=true`, { headers: { Authorization: `Bearer ${config.pollinationsKey}` }, signal: AbortSignal.timeout(90_000) });
  if (!r.ok || !/image\//.test(r.headers.get('content-type') || '')) throw Object.assign(new Error(`pollinations ${r.status}`), { status: r.status });
  return { buffer: Buffer.from(await r.arrayBuffer()), mime: r.headers.get('content-type').split(';')[0] };
}
async function nvidiaFlux(prompt, w, h, seed) {
  const r = await fetch('https://ai.api.nvidia.com/v1/genai/black-forest-labs/flux.1-schnell', {
    method: 'POST', headers: { Authorization: `Bearer ${config.nvidiaKey}`, 'Content-Type': 'application/json', Accept: 'application/json' },
    body: JSON.stringify({ prompt, width: w, height: h, seed, steps: 4 }), signal: AbortSignal.timeout(90_000),
  });
  if (!r.ok) throw Object.assign(new Error(`nvidia ${r.status}: ${(await r.text()).slice(0, 160)}`), { status: r.status });
  const j = await r.json(); const b64 = j.artifacts?.[0]?.base64 || j.image;
  if (!b64 || j.artifacts?.[0]?.finishReason === 'CONTENT_FILTERED') throw new Error('nvidia: no image');
  const buffer = Buffer.from(b64, 'base64');
  return { buffer, mime: buffer[0] === 0x89 ? 'image/png' : 'image/jpeg' };
}
async function geminiImage(prompt) {
  const model = config.geminiImageModel || 'gemini-2.5-flash-image';
  const r = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent`, {
    method: 'POST', headers: { 'Content-Type': 'application/json', 'x-goog-api-key': config.geminiKey },
    body: JSON.stringify({ contents: [{ parts: [{ text: prompt }] }], generationConfig: { responseModalities: ['IMAGE'] } }), signal: AbortSignal.timeout(90_000),
  });
  if (!r.ok) throw Object.assign(new Error(`gemini ${r.status}: ${(await r.text()).slice(0, 160)}`), { status: r.status });
  const j = await r.json();
  const part = j.candidates?.[0]?.content?.parts?.find(p => p.inlineData?.data);
  if (!part) throw new Error('gemini: no image');
  return { buffer: Buffer.from(part.inlineData.data, 'base64'), mime: part.inlineData.mimeType || 'image/png' };
}
