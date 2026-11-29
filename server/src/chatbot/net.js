// Safe outbound HTTP for Cairn Chat tools. Every request the AI can trigger with a user-chosen URL goes through
// safeGet(): http(s) only, ports 80/443, and every DNS answer is checked at connect time (so DNS rebinding can't
// slip a private address in between the check and the request). Bodies are capped and time-limited.
import http from 'node:http';
import https from 'node:https';
import dns from 'node:dns';
import net from 'node:net';
import zlib from 'node:zlib';

export const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';

/** True for loopback, private, link-local, CGNAT, multicast, reserved and other non-public addresses. */
export function isPrivateIp(ip) {
  if (net.isIPv4(ip)) {
    const [a, b] = ip.split('.').map(Number);
    return a === 0 || a === 10 || a === 127 || (a === 100 && b >= 64 && b <= 127) || (a === 169 && b === 254) || (a === 172 && b >= 16 && b <= 31)
      || (a === 192 && b === 168) || (a === 192 && b === 0) || (a === 198 && (b === 18 || b === 19)) || a >= 224;
  }
  if (net.isIPv6(ip)) {
    const x = ip.toLowerCase();
    if (x === '::' || x === '::1') return true;
    const m = x.match(/^::ffff:(\d+\.\d+\.\d+\.\d+)$/); if (m) return isPrivateIp(m[1]);
    return /^(fc|fd|fe8|fe9|fea|feb|ff)/.test(x) || x.startsWith('64:ff9b') || x.startsWith('2001:db8');
  }
  return true;
}

function safeLookup(host, opts, cb) {
  dns.lookup(host, { ...opts, all: true }, (err, list) => {
    if (err) return cb(err);
    const ok = (list || []).filter(a => !isPrivateIp(a.address));
    if (!ok.length) return cb(Object.assign(new Error('Blocked address'), { code: 'EBLOCKED' }));
    if (opts && opts.all) return cb(null, ok);
    cb(null, ok[0].address, ok[0].family);
  });
}

export function checkUrl(raw) {
  let u; try { u = new URL(raw); } catch { throw Object.assign(new Error('Invalid URL'), { code: 'EBADURL' }); }
  if (!/^https?:$/.test(u.protocol)) throw Object.assign(new Error('Only http and https links can be read'), { code: 'EBADURL' });
  if (u.username || u.password) throw Object.assign(new Error('Links with credentials are not allowed'), { code: 'EBADURL' });
  if (u.port && !['80', '443'].includes(u.port)) throw Object.assign(new Error('Only standard web ports are allowed'), { code: 'EBADURL' });
  const h = u.hostname.replace(/^\[|\]$/g, '');
  if (net.isIP(h) && isPrivateIp(h)) throw Object.assign(new Error('Blocked address'), { code: 'EBLOCKED' });
  if (/^(localhost|.*\.localhost|.*\.local|.*\.internal)$/i.test(h)) throw Object.assign(new Error('Blocked address'), { code: 'EBLOCKED' });
  return u;
}

/**
 * GET a public URL. Returns { status, url, headers, body: Buffer }. Follows up to 4 redirects, re-checking each hop.
 */
export async function safeGet(raw, { timeout = 9000, maxBytes = 2_000_000, headers = {}, redirects = 4 } = {}) {
  let url = checkUrl(raw);
  for (let hop = 0; hop <= redirects; hop++) {
    const res = await once(url, { timeout, maxBytes, headers });
    if ([301, 302, 303, 307, 308].includes(res.status) && res.headers.location) {
      url = checkUrl(new URL(res.headers.location, url).href);
      continue;
    }
    return { ...res, url: url.href };
  }
  throw Object.assign(new Error('Too many redirects'), { code: 'EREDIRECT' });
}

function once(url, { timeout, maxBytes, headers }) {
  return new Promise((resolve, reject) => {
    const mod = url.protocol === 'https:' ? https : http;
    const req = mod.request(url, {
      method: 'GET', lookup: safeLookup, timeout,
      headers: { 'User-Agent': UA, 'Accept-Language': 'en-IN,en;q=0.9,hi;q=0.8', Accept: '*/*', 'Accept-Encoding': 'gzip, deflate, br', ...headers },
    }, (res) => {
      if (res.statusCode >= 300 && res.statusCode < 400) { res.resume(); return resolve({ status: res.statusCode, headers: res.headers, body: Buffer.alloc(0) }); }
      const enc = String(res.headers['content-encoding'] || '').toLowerCase();
      const stream = enc === 'gzip' ? res.pipe(zlib.createGunzip()) : enc === 'deflate' ? res.pipe(zlib.createInflate()) : enc === 'br' ? res.pipe(zlib.createBrotliDecompress()) : res;
      const chunks = []; let size = 0; let done = false;
      const finish = () => { if (done) return; done = true; resolve({ status: res.statusCode, headers: res.headers, body: Buffer.concat(chunks) }); };
      stream.on('data', (c) => { size += c.length; if (size > maxBytes) { chunks.push(c.subarray(0, Math.max(0, c.length - (size - maxBytes)))); req.destroy(); finish(); return; } chunks.push(c); });
      stream.on('end', finish);
      stream.on('error', (e) => { if (chunks.length) finish(); else if (!done) { done = true; reject(e); } });
    });
    req.on('timeout', () => req.destroy(Object.assign(new Error('Timed out'), { code: 'ETIMEDOUT' })));
    req.on('error', reject);
    req.end();
  });
}

/** Fetch for fixed, trusted API hosts (news, weather, markets): plain fetch with a timeout. */
export async function getJson(url, ms = 8000, headers = {}) {
  const r = await fetch(url, { headers: { 'User-Agent': UA, Accept: 'application/json', ...headers }, signal: AbortSignal.timeout(ms) });
  if (!r.ok) throw Object.assign(new Error(`HTTP ${r.status}`), { status: r.status });
  return r.json();
}
export async function getText(url, ms = 8000, headers = {}) {
  const r = await fetch(url, { headers: { 'User-Agent': UA, 'Accept-Language': 'en-IN,en;q=0.9', ...headers }, signal: AbortSignal.timeout(ms) });
  if (!r.ok) throw Object.assign(new Error(`HTTP ${r.status}`), { status: r.status });
  return r.text();
}
