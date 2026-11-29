// Ready-made, high-quality photos for Cairn Chat. When someone asks for an image, Cairn shows real photos first
// (like a person sharing great pictures) and only generates one with AI when asked or when nothing fits.
// Sources: Pexels and Unsplash (free keys, best for everyday/aesthetic photos) and Openverse (keyless, openly licensed
// photos from Wikimedia Commons, Flickr and museums; best for real places, landmarks, animals and things).
import { config } from '../config.js';
import { getJson } from './net.js';

const cache = new Map();
async function cached(key, fn) {
  const hit = cache.get(key);
  if (hit && hit.t > Date.now() - 30 * 60_000) return hit.v;
  const v = await fn();
  cache.set(key, { t: Date.now(), v });
  if (cache.size > 300) cache.delete(cache.keys().next().value);
  return v;
}

const ORIENT = { landscape: 'landscape', portrait: 'portrait', square: 'square', wide: 'landscape' };

async function pexels(q, n, orientation) {
  if (!config.pexelsKey) return [];
  const o = ORIENT[orientation];
  const j = await getJson(`https://api.pexels.com/v1/search?query=${encodeURIComponent(q)}&per_page=${Math.min(15, n + 4)}${o ? `&orientation=${o}` : ''}`, 8000, { Authorization: config.pexelsKey });
  return (j.photos || []).map(p => ({
    src: p.src?.large2x || p.src?.large, thumb: p.src?.large || p.src?.medium, width: p.width, height: p.height,
    title: p.alt || q, credit: p.photographer ? `${p.photographer} · Pexels` : 'Pexels', link: p.url, license: 'Pexels License', provider: 'pexels', color: p.avg_color,
  }));
}

async function unsplash(q, n, orientation) {
  if (!config.unsplashKey) return [];
  const o = orientation === 'square' ? 'squarish' : ORIENT[orientation];
  const j = await getJson(`https://api.unsplash.com/search/photos?query=${encodeURIComponent(q)}&per_page=${Math.min(15, n + 4)}&content_filter=high${o ? `&orientation=${o}` : ''}`, 8000, { Authorization: `Client-ID ${config.unsplashKey}`, 'Accept-Version': 'v1' });
  return (j.results || []).map(p => ({
    src: p.urls?.regular, thumb: p.urls?.small, width: p.width, height: p.height, title: p.alt_description || p.description || q,
    credit: p.user?.name ? `${p.user.name} · Unsplash` : 'Unsplash', link: `${p.links?.html || 'https://unsplash.com'}?utm_source=cairn&utm_medium=referral`, license: 'Unsplash License', provider: 'unsplash', color: p.color,
  }));
}

/** Wikimedia originals can be 6000px+; phones get a 1280px rendition instead. */
function wikiThumb(url, width, px = 1280) {
  const m = String(url).match(/^https:\/\/upload\.wikimedia\.org\/wikipedia\/commons\/([0-9a-f])\/([0-9a-f]{2})\/([^/?#]+)$/);
  if (!m || !width || width <= px) return url;
  const name = m[3];
  if (/\.(tiff?|pdf|djvu)$/i.test(name)) return null;
  return `https://upload.wikimedia.org/wikipedia/commons/thumb/${m[1]}/${m[2]}/${name}/${px}px-${name}${/\.svg$/i.test(name) ? '.png' : ''}`;
}

const LICENSES = { cc0: 'CC0', pdm: 'Public domain', by: 'CC BY', 'by-sa': 'CC BY-SA', 'by-nd': 'CC BY-ND', 'by-nc': 'CC BY-NC', 'by-nc-sa': 'CC BY-NC-SA', 'by-nc-nd': 'CC BY-NC-ND' };

async function openverse(q, n, orientation) {
  const ar = orientation === 'portrait' ? 'tall' : orientation === 'square' ? 'square' : orientation ? 'wide' : '';
  const url = `https://api.openverse.org/v1/images/?q=${encodeURIComponent(q)}&page_size=${Math.min(20, n * 3)}&mature=false&category=photograph,digitized_artwork${ar ? `&aspect_ratio=${ar}` : ''}`;
  let j = await getJson(url, 9000).catch(() => null);
  // Category filters can be too strict for diagrams, logos and illustrations: retry without them.
  if (!j?.results?.length) j = await getJson(`https://api.openverse.org/v1/images/?q=${encodeURIComponent(q)}&page_size=${Math.min(20, n * 3)}&mature=false`, 9000);
  return (j.results || [])
    .filter(r => r.url && /^https:/.test(r.url) && !/\.(tiff?|pdf|djvu|gif)$/i.test(r.url))
    .map(r => {
      const big = (r.width || 0) >= 900 || (r.height || 0) >= 900;
      const src = r.source === 'wikimedia' ? wikiThumb(r.url, r.width) : r.url;
      return src && {
        src, thumb: r.thumbnail || src, width: r.width || 1200, height: r.height || 800, title: r.title || q,
        credit: [r.creator, r.source === 'wikimedia' ? 'Wikimedia Commons' : r.source === 'flickr' ? 'Flickr' : r.provider].filter(Boolean).join(' · ').slice(0, 80),
        link: r.foreign_landing_url || r.url, license: LICENSES[r.license] || String(r.license || '').toUpperCase(), provider: 'openverse', big,
      };
    })
    .filter(Boolean)
    .sort((a, b) => Number(b.big) - Number(a.big));
}

/**
 * Finds ready-made photos. kind "specific" (a real place, person, landmark, product, species…) prefers Openverse;
 * "generic" (moods, scenes, aesthetics, wallpapers, food, nature) prefers Pexels/Unsplash.
 */
export async function findImages(query, { count = 4, orientation = '', kind = 'generic' } = {}) {
  const q = String(query || '').trim().slice(0, 120);
  if (!q) return [];
  const n = Math.max(1, Math.min(8, Number(count) || 4));
  return cached(`${kind}:${orientation}:${n}:${q.toLowerCase()}`, async () => {
    const stock = async () => { const a = await pexels(q, n, orientation).catch(() => []); return a.length ? a : unsplash(q, n, orientation).catch(() => []); };
    const open = () => openverse(q, n, orientation).catch(() => []);
    const order = kind === 'specific' ? [open, stock] : [stock, open];
    let out = [];
    for (const f of order) { out = out.concat(await f()); if (out.length >= n) break; }
    const seen = new Set();
    const uniq = out.filter(im => im.src && !seen.has(im.src) && seen.add(im.src));
    // Variety: one photo per photographer first, then fill up with the rest.
    const by = new Set(), first = [], rest = [];
    for (const im of uniq) (by.has(im.credit) ? rest : (by.add(im.credit), first)).push(im);
    return [...first, ...rest].slice(0, n);
  });
}
