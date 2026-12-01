// Cairn's cloud voice, built to always answer: ElevenLabs when a key is set, otherwise (or when it fails) Google's
// keyless voice. Hinglish (Hindi typed in English letters) is converted to Devanagari first, so the Hindi voice says
// "tareeke" and "samajhte" like a person instead of reading them as English words.
import { elevenTTS, speakable } from './eleven.js';
import { config } from '../config.js';

const UA = 'Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36';

// Everyday Hindi words that are not English words. A reply with enough of them is Hinglish.
const HI_WORDS = new Set(('hai hain ho hoga hogi hoge tha thi the kya kyu kyun kyon kaise kaisa kaisi kab kaha kahan kaun kitna kitni kitne nahi nahin na mat ' +
  'mai main mein mujhe mujhko mera meri mere hum hamara hamari tum tumhara tumhari tu tera teri tere aap aapka aapki aapke woh wo vo ye yeh yahan wahan ' +
  'ka ki ke ko se par pe tak bhi aur ya lekin magar toh to bas sirf abhi ab phir fir jab tab agar warna chahiye chahte chahta chahti ' +
  'kar karo karna karke karte karta karti kiya kiye raha rahi rahe rha rhi rhe hua hui hue gaya gayi gaye jaata jaati jaana jao chal chalo chalta ' +
  'dekh dekho dekhna bata batao batana samajh samjho samajhte samjha samjhao sun suno bol bolo bolna likh likho padh padho de do dena lo lena le ' +
  'accha acha achha theek thik sahi galat bahut bohot thoda zyada jyada kam bada badi bade chota choti chhota sab kuch koi kisi ' +
  'yaar bhai dost arre arey haan han ji matlab waise vaise jaise aisa aise waisa kaafi kafi tarah tareeka tareeke tarika din raat aaj kal ' +
  'paise rupaye ghar kaam baat log sawal jawab dhyan pyaar khana pani').split(' '));

export function isHinglish(text) {
  const words = String(text || '').toLowerCase().match(/[a-z']+/g) || [];
  if (words.length < 2) return false;
  const hits = words.filter(w => HI_WORDS.has(w)).length;
  return hits >= 2 && hits / words.length >= 0.18;
}
const devanagariShare = (t) => (String(t).match(/[\u0900-\u097F]/g) || []).length / Math.max(1, String(t).replace(/\s/g, '').length);

const cache = new Map();
/** Latin Hinglish → Devanagari with Google Input Tools (keyless). Returns null when it can't. */
export async function toDevanagari(text, { timeoutMs = 4000 } = {}) {
  const key = String(text);
  if (cache.has(key)) return cache.get(key);
  // Input Tools takes short pieces; keep punctuation as separators so sentences stay sentences.
  const pieces = key.split(/([.,!?;:\n।]+)/);
  const out = await Promise.all(pieces.map(async (p) => {
    if (!/[A-Za-z]/.test(p) || p.length > 400) return p;
    const r = await fetch(`https://inputtools.google.com/request?text=${encodeURIComponent(p)}&itc=hi-t-i0-und&num=1&cp=0&cs=1&ie=utf-8&oe=utf-8`, { headers: { 'User-Agent': UA }, signal: AbortSignal.timeout(timeoutMs) });
    if (!r.ok) throw new Error(`inputtools ${r.status}`);
    const j = await r.json();
    if (j?.[0] !== 'SUCCESS') throw new Error('inputtools failed');
    return j[1].map(([, cands]) => cands?.[0] ?? '').join(' ');
  })).catch(() => null);
  const v = out ? out.join('') : null;
  if (v) { cache.set(key, v); if (cache.size > 500) cache.delete(cache.keys().next().value); }
  return v;
}

/** Splits text into pieces of at most [max] characters at sentence, then word boundaries. */
export function pieces(text, max = 190) {
  const out = [];
  for (const sentence of String(text).split(/(?<=[.!?।])\s+/)) {
    let s = sentence.trim();
    while (s.length > max) {
      let cut = s.lastIndexOf(' ', max); if (cut < 40) cut = max;
      out.push(s.slice(0, cut).trim()); s = s.slice(cut).trim();
    }
    if (s) out.push(s);
  }
  // Merge tiny neighbours so there are fewer requests (and fewer joins in the audio).
  const merged = [];
  for (const p of out) { const last = merged[merged.length - 1]; if (last && last.length + p.length + 1 <= max) merged[merged.length - 1] = last + ' ' + p; else merged.push(p); }
  return merged;
}

/** Google's keyless voice. tl: 'hi', 'en-IN', 'fr', ... Returns one MP3 buffer (pieces joined back to back). */
export async function googleTTS(text, tl = 'en-IN', { signal } = {}) {
  const parts = pieces(text);
  if (!parts.length) throw new Error('nothing to say');
  const one = async (q, i) => {
    const url = `https://translate.google.com/translate_tts?ie=UTF-8&client=tw-ob&tl=${encodeURIComponent(tl)}&total=${parts.length}&idx=${i}&textlen=${q.length}&q=${encodeURIComponent(q)}`;
    for (let attempt = 0; attempt < 2; attempt++) {
      const r = await fetch(url, { headers: { 'User-Agent': UA, Referer: 'https://translate.google.com/' }, signal: signal || AbortSignal.timeout(10_000) }).catch((e) => ({ ok: false, status: 0, e }));
      if (r.ok && /audio/.test(r.headers.get('content-type') || '')) return Buffer.from(await r.arrayBuffer());
      if (r.status && r.status !== 429 && r.status < 500) break;
    }
    throw Object.assign(new Error('google tts failed'), { status: 502 });
  };
  const bufs = [];
  // A few at a time keeps it quick without tripping the rate limit.
  for (let i = 0; i < parts.length; i += 4) bufs.push(...await Promise.all(parts.slice(i, i + 4).map((q, k) => one(q, i + k))));
  return Buffer.concat(bufs);
}

/** Which language a reply should be spoken in: explicit BCP-47 (flashcards), Devanagari → hi, Hinglish → hi, else en-IN. */
export function speechLang(text, lang) {
  if (lang && /^[a-z]{2,3}(-[A-Za-z]{2,4})?$/.test(lang) && !/^(en|hi)$/.test(lang)) return { tl: lang, hinglish: false };
  if (lang === 'hi' || devanagariShare(text) > 0.3) return { tl: 'hi', hinglish: false };
  if (lang !== 'en' && isHinglish(text)) return { tl: 'hi', hinglish: true };
  return { tl: 'en-IN', hinglish: false };
}

/**
 * Speaks text. Returns { provider, stream } (ElevenLabs, a web stream) or { provider, buffer } (Google).
 * Tries every provider before giving up, so a missing key or an exhausted quota never silences Cairn.
 */
export async function synthesize(rawText, { lang, voice, signal } = {}) {
  const text = speakable(rawText);
  if (!text) throw Object.assign(new Error('text required'), { status: 400 });
  const { tl, hinglish } = speechLang(text, lang);
  const foreign = !/^(hi|en-IN)$/.test(tl);
  if (config.elevenKey && !foreign) {
    try { const r = await elevenTTS(text, { voice, signal }); return { provider: 'elevenlabs', stream: r.body }; }
    catch (e) { if (signal?.aborted) throw e; console.warn('[chat] elevenlabs failed, using google voice:', e.status || '', String(e.message).slice(0, 140)); }
  }
  const said = hinglish ? (await toDevanagari(text)) || text : text;
  return { provider: 'google', buffer: await googleTTS(said, tl, { signal }) };
}
