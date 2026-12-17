// @ts-check
// Removes secrets before anything is written to logs or traces: passwords and OTPs the agent typed, card numbers,
// CVVs, bearer tokens, API keys, cookies and anything registered as a secret for the current task.
'use strict';

const PATTERNS = [
  [/\b(?:\d[ -]?){13,19}\b/g, '[card]'],                                            // card-like digit runs
  [/\b(bearer|token|authorization)\s*[:=]?\s*[A-Za-z0-9._~+/=-]{12,}/gi, '$1 [redacted]'],
  [/\b(anon_[A-Za-z0-9_-]{6,}\.[A-Za-z0-9_-]{10,})\b/g, '[token]'],
  [/\b(sk|pk|rk|gsk|xox[abp]|ghp|gho|github_pat|AIza)[-_A-Za-z0-9]{16,}\b/g, '[key]'],
  [/("?(?:password|passwd|pwd|otp|cvv|cvc|pin|secret|api[_-]?key|access[_-]?token|refresh[_-]?token|cookie|set-cookie)"?\s*[:=]\s*)("[^"]*"|'[^']*'|[^\s,}]+)/gi, '$1"[redacted]"'],
];

class Redactor {
  constructor() { /** @type {Set<string>} */ this.secrets = new Set(); }
  /** Registers an exact value (e.g. text typed into a password field) to mask everywhere. @param {any} v */
  add(v) { const s = String(v ?? ''); if (s.length >= 3) this.secrets.add(s); }
  /** @param {string} s */
  text(s) {
    let t = String(s ?? '');
    for (const sec of this.secrets) t = t.split(sec).join('[secret]');
    for (const [re, rep] of PATTERNS) t = t.replace(/** @type {RegExp} */ (re), /** @type {string} */ (rep));
    return t;
  }
  /** Deep-redacts any JSON-able value. @param {any} v @returns {any} */
  value(v) {
    if (typeof v === 'string') return this.text(v);
    if (Array.isArray(v)) return v.map(x => this.value(x));
    if (v && typeof v === 'object') {
      /** @type {Record<string, any>} */ const o = {};
      for (const [k, x] of Object.entries(v)) o[k] = /^(password|passwd|otp|cvv|cvc|pin|secret|token|accessToken|refreshToken|authorization|cookie)$/i.test(k) ? '[redacted]' : this.value(x);
      return o;
    }
    return v;
  }
}

/** Fields whose typed value must never be logged. @param {{ type?: string, name?: string, autocomplete?: string, label?: string }} f */
function sensitiveField(f) {
  return f.type === 'password' || /^cc-|one-time-code/.test(f.autocomplete || '') ||
    /pass(word)?|otp|one.?time|verification.?code|card.?num|cvv|cvc|security.?code|\bpin\b/i.test(`${f.name || ''} ${f.label || ''}`);
}

module.exports = { Redactor, sensitiveField };
