// @ts-check
// Small async helpers shared by the agent. Nothing here sleeps for a fixed time on its own: every wait is either a
// deadline (give up after ms) or a condition poll (resolve as soon as the condition holds).
'use strict';

class TimeoutError extends Error {
  /** @param {string} what @param {number} ms */
  constructor(what, ms) { super(`${what} timed out after ${Math.round(ms / 1000)}s`); this.name = 'TimeoutError'; this.ms = ms; }
}
class AbortError extends Error { constructor(msg = 'Stopped') { super(msg); this.name = 'AbortError'; } }

/**
 * Rejects with TimeoutError after ms (or resolves with fallback() if given). The timer is always cleared.
 * @template T
 * @param {Promise<T>} p
 * @param {number} ms
 * @param {string} [what]
 * @param {() => T} [fallback]
 * @returns {Promise<T>}
 */
function withTimeout(p, ms, what = 'operation', fallback) {
  /** @type {any} */ let t;
  const timer = new Promise((resolve, reject) => { t = setTimeout(() => (fallback ? resolve(fallback()) : reject(new TimeoutError(what, ms))), ms); });
  return /** @type {Promise<T>} */ (Promise.race([p, timer]).finally(() => clearTimeout(t)));
}

/**
 * Resolves after ms unless the signal aborts first (then rejects). Used only for retry backoff, never as a "settle" wait.
 * @param {number} ms
 * @param {AbortSignal} [signal]
 * @returns {Promise<void>}
 */
function delay(ms, signal) {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) return reject(new AbortError());
    const t = setTimeout(() => { signal?.removeEventListener('abort', onAbort); resolve(); }, ms);
    function onAbort() { clearTimeout(t); reject(new AbortError()); }
    signal?.addEventListener('abort', onAbort, { once: true });
  });
}

/**
 * Polls cond() until it returns a truthy value or the deadline passes. Returns the value, or null on timeout.
 * @template T
 * @param {() => T | Promise<T>} cond
 * @param {{ timeout?: number, interval?: number, signal?: AbortSignal }} [opts]
 * @returns {Promise<T | null>}
 */
async function waitFor(cond, { timeout = 5000, interval = 100, signal } = {}) {
  const end = Date.now() + timeout;
  for (;;) {
    if (signal?.aborted) throw new AbortError();
    let v; try { v = await cond(); } catch { v = null; }
    if (v) return v;
    if (Date.now() >= end) return null;
    await delay(Math.min(interval, Math.max(1, end - Date.now())), signal);
  }
}

/** Exponential backoff with jitter: attempt 0 → ~base, 1 → ~2·base … capped. @param {number} attempt */
function backoff(attempt, base = 800, cap = 8000) {
  const d = Math.min(cap, base * 2 ** attempt);
  return Math.round(d * (0.75 + Math.random() * 0.5));
}

/**
 * Retries fn on errors that isRetryable(e) accepts, with backoff, until attempts run out or the deadline passes.
 * @template T
 * @param {(attempt: number) => Promise<T>} fn
 * @param {{ attempts?: number, isRetryable?: (e: any) => boolean, signal?: AbortSignal, deadline?: number, onRetry?: (e: any, attempt: number, wait: number) => void, base?: number, cap?: number }} [opts]
 * @returns {Promise<T>}
 */
async function retry(fn, { attempts = 3, isRetryable = () => true, signal, deadline = Infinity, onRetry, base = 800, cap = 8000 } = {}) {
  let last;
  for (let i = 0; i < attempts; i++) {
    if (signal?.aborted) throw new AbortError();
    try { return await fn(i); } catch (e) {
      last = e;
      if (signal?.aborted) throw e;
      // A server-provided wait (e.retryAfter, ms) wins over our own backoff when it is longer.
      const wait = Math.max(backoff(i, base, cap), Number(e?.retryAfter) || 0);
      if (i === attempts - 1 || !isRetryable(e) || Date.now() + wait >= deadline) throw e;
      onRetry?.(e, i, wait);
      await delay(wait, signal);
    }
  }
  throw last;
}

/** AbortSignal that fires when any input fires or after ms. @param {(AbortSignal|undefined)[]} signals @param {number} [ms] */
function anySignal(signals, ms) {
  const list = /** @type {AbortSignal[]} */ (signals.filter(Boolean));
  if (ms != null && Number.isFinite(ms)) list.push(AbortSignal.timeout(Math.max(1, ms)));
  return list.length === 1 ? list[0] : AbortSignal.any(list);
}

/** Collapses whitespace and cuts to n chars with an ellipsis. @param {any} s @param {number} n */
const short = (s, n) => { const t = String(s ?? '').replace(/\s+/g, ' ').trim(); return t.length > n ? t.slice(0, n - 1) + '…' : t; };

module.exports = { TimeoutError, AbortError, withTimeout, delay, waitFor, backoff, retry, anySignal, short };
