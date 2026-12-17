// @ts-check
// Validates what the model sends before anything touches the browser: tool names, JSON arguments, required fields,
// types and enums. Every problem becomes a short, actionable error the model can fix on its next step, instead of a
// tool running with `{}` and failing somewhere confusing.
'use strict';

/**
 * Parses tool-call arguments. Accepts objects, JSON strings, and the common ways models break JSON
 * (code fences, trailing commas, single quotes around keys/values, a JSON object followed by junk).
 * @param {unknown} raw
 * @returns {{ ok: true, args: Record<string, any>, repaired?: boolean } | { ok: false, error: string }}
 */
function parseArgs(raw) {
  if (raw == null || raw === '') return { ok: true, args: {} };
  if (typeof raw === 'object' && !Array.isArray(raw)) return { ok: true, args: /** @type {any} */ (raw) };
  if (typeof raw !== 'string') return { ok: false, error: `arguments must be a JSON object, got ${Array.isArray(raw) ? 'array' : typeof raw}` };
  const s = raw.trim();
  const tryParse = (/** @type {string} */ t) => { try { const v = JSON.parse(t); return v && typeof v === 'object' && !Array.isArray(v) ? v : undefined; } catch { return undefined; } };
  let v = tryParse(s);
  if (v) return { ok: true, args: v };
  // Repairs, from least to most invasive.
  let t = s.replace(/^```(?:json)?\s*|\s*```$/g, '');
  const m = t.match(/\{[\s\S]*\}/); if (m) t = m[0];
  v = tryParse(t) || tryParse(t.replace(/,\s*([}\]])/g, '$1')) ||
    tryParse(t.replace(/,\s*([}\]])/g, '$1').replace(/'([^'\\]*)'\s*:/g, '"$1":').replace(/:\s*'([^'\\]*)'/g, ': "$1"'));
  if (v) return { ok: true, args: v, repaired: true };
  return { ok: false, error: `arguments are not valid JSON (${s.slice(0, 80)}${s.length > 80 ? '…' : ''})` };
}

/**
 * Checks args against a tool's JSON schema (the subset our DEFS use) and coerces safe cases ("12" → 12, "true" → true).
 * @param {{ function: { name: string, parameters?: any } }} def
 * @param {Record<string, any>} args
 * @returns {{ ok: true, args: Record<string, any> } | { ok: false, error: string }}
 */
function validateArgs(def, args) {
  const schema = def.function.parameters || { properties: {}, required: [] };
  const props = schema.properties || {};
  const out = { ...args };
  const problems = [];
  for (const req of schema.required || []) if (out[req] === undefined || out[req] === null || out[req] === '') problems.push(`"${req}" is required`);
  for (const [k, v] of Object.entries(out)) {
    const p = props[k];
    if (!p) { delete out[k]; continue; } // unknown keys are dropped, not fatal
    if (v === undefined || v === null) { delete out[k]; continue; }
    if (p.type === 'number' || p.type === 'integer') {
      const n = typeof v === 'number' ? v : typeof v === 'string' && v.trim() !== '' ? Number(v.trim().replace(/^\[|\]$/g, '')) : NaN;
      if (!Number.isFinite(n)) problems.push(`"${k}" must be a number`); else out[k] = n;
    } else if (p.type === 'boolean') {
      if (typeof v === 'boolean') continue;
      if (v === 'true' || v === 1 || v === '1') out[k] = true; else if (v === 'false' || v === 0 || v === '0') out[k] = false; else problems.push(`"${k}" must be true or false`);
    } else if (p.type === 'string') {
      if (typeof v === 'number' || typeof v === 'boolean') out[k] = String(v);
      else if (typeof v !== 'string') problems.push(`"${k}" must be a string`);
      if (p.enum && typeof out[k] === 'string') {
        const hit = p.enum.find((/** @type {string} */ e) => e.toLowerCase() === String(out[k]).toLowerCase());
        if (hit) out[k] = hit; else problems.push(`"${k}" must be one of ${p.enum.join(', ')}`);
      }
    } else if (p.type === 'array') {
      if (!Array.isArray(v)) problems.push(`"${k}" must be an array`);
      else if (p.items?.type === 'number') { const a = v.map(Number); if (a.some(x => !Number.isFinite(x))) problems.push(`"${k}" must be an array of numbers`); else out[k] = a; }
    }
  }
  if (problems.length) return { ok: false, error: `invalid arguments for ${def.function.name}: ${problems.join('; ')}` };
  return { ok: true, args: out };
}

/**
 * Normalises one model message into validated tool calls. Also recovers calls that models print as text
 * (`<tool_call>{...}</tool_call>`, ```json {"name":..,"arguments":..}```), which some free models do.
 * @param {any} message
 * @param {Array<{ function: { name: string, parameters?: any } }>} defs
 * @returns {{ calls: Array<{ id: string, name: string, args?: Record<string, any>, error?: string, raw: any }>, textCalls: boolean }}
 */
function normalizeCalls(message, defs) {
  const byName = new Map(defs.map(d => [d.function.name, d]));
  let raw = Array.isArray(message?.tool_calls) ? message.tool_calls : [];
  let textCalls = false;
  if (!raw.length && typeof message?.content === 'string') {
    const found = extractTextCalls(message.content, byName);
    if (found.length) { raw = found; textCalls = true; }
  }
  const calls = raw.map((/** @type {any} */ c, /** @type {number} */ i) => {
    const id = c?.id || `call_${i}_${Date.now().toString(36)}`;
    const name = String(c?.function?.name || c?.name || '').trim();
    const def = byName.get(name);
    if (!def) return { id, name, raw: c, error: `unknown tool "${name || '(empty)'}". Valid tools: ${[...byName.keys()].join(', ')}` };
    const p = parseArgs(c?.function?.arguments ?? c?.arguments);
    if (!p.ok) return { id, name, raw: c, error: `${/** @type {any} */ (p).error}. Resend ${name} with a valid JSON object for its arguments.` };
    const v = validateArgs(def, p.args);
    if (!v.ok) return { id, name, raw: c, error: `${/** @type {any} */ (v).error}. Fix the arguments and call ${name} again.` };
    return { id, name, args: v.args, raw: c };
  });
  return { calls, textCalls };
}

/** @param {string} text @param {Map<string, any>} byName */
function extractTextCalls(text, byName) {
  const out = [];
  const blocks = [...text.matchAll(/<tool_call>\s*([\s\S]*?)\s*<\/tool_call>/g)].map(m => m[1]);
  if (!blocks.length) for (const m of text.matchAll(/```(?:json)?\s*(\{[\s\S]*?\})\s*```/g)) blocks.push(m[1]);
  if (!blocks.length) { const t = text.trim(); if (/^\{[\s\S]*\}$/.test(t)) blocks.push(t); }
  for (const b of blocks) {
    const p = parseArgs(b);
    if (!p.ok) continue;
    const name = p.args.name || p.args.tool || p.args.function;
    if (typeof name !== 'string' || !byName.has(name)) continue;
    out.push({ id: '', function: { name, arguments: JSON.stringify(p.args.arguments || p.args.parameters || p.args.args || {}) } });
  }
  return out;
}

module.exports = { parseArgs, validateArgs, normalizeCalls };
