// Models often do the maths in their head and write a wrong figure next to a correct ```ui calculator.
// fixCalcText() runs each calculator's formulas with its default inputs and corrects money amounts in the prose
// that match neither an input nor an output.

export function evalExpr(src, vars) {
  const s = String(src || '').replace(/\*\*/g, '^').replace(/×/g, '*').replace(/÷/g, '/'); let i = 0;
  const ws = () => { while (i < s.length && /\s/.test(s[i])) i++; };
  const eat = (c) => { ws(); if (s[i] === c) { i++; return true; } return false; };
  const D = Math.PI / 180;
  const FN = { min: Math.min, max: Math.max, floor: Math.floor, ceil: Math.ceil, abs: Math.abs, sqrt: Math.sqrt, pow: Math.pow, log: Math.log10, log10: Math.log10, ln: Math.log, exp: Math.exp,
    sin: Math.sin, cos: Math.cos, tan: Math.tan, asin: Math.asin, acos: Math.acos, atan: Math.atan, atan2: Math.atan2,
    sind: (a) => Math.sin(a * D), cosd: (a) => Math.cos(a * D), tand: (a) => Math.tan(a * D), asind: (a) => Math.asin(a) / D, acosd: (a) => Math.acos(a) / D, atand: (a) => Math.atan(a) / D,
    rad: (a) => a * D, deg: (a) => a / D, cbrt: Math.cbrt, hypot: Math.hypot, sign: Math.sign,
    round: (a, d) => d ? Math.round(a * 10 ** d) / 10 ** d : Math.round(a) };
  const expr = () => { let v = term(); for (;;) { if (eat('+')) v += term(); else if (eat('-')) v -= term(); else return v; } };
  const term = () => { let v = unary(); for (;;) { if (eat('*')) v *= unary(); else if (eat('/')) v /= unary(); else if (eat('%')) v %= unary(); else return v; } };
  const unary = () => eat('-') ? -unary() : eat('+') ? unary() : power();
  const power = () => { const b = atom(); return eat('^') ? b ** unary() : b; };
  function atom() {
    ws();
    if (eat('(')) { const v = expr(); if (!eat(')')) throw Error('Missing )'); return v; }
    const m = /^(\d*\.?\d+(?:[eE][-+]?\d+)?)/.exec(s.slice(i)); if (m) { i += m[1].length; return parseFloat(m[1]); }
    const n = /^[A-Za-z_]\w*/.exec(s.slice(i)); if (!n) throw Error('Bad expression'); i += n[0].length;
    if (eat('(')) { const args = []; if (!eat(')')) { do args.push(expr()); while (eat(',')); if (!eat(')')) throw Error('Missing )'); }
      const f = FN[n[0].toLowerCase()]; if (!f) throw Error('Unknown ' + n[0]); return f(...args); }
    if (/^pi$/i.test(n[0])) return Math.PI; if (/^e$/i.test(n[0])) return Math.E;
    if (Object.hasOwn(vars, n[0])) return vars[n[0]]; throw Error('Unknown ' + n[0]);
  }
  const v = expr(); ws(); if (i < s.length) throw Error('Unexpected ' + s[i]); return v;
}

const MONEY = /(₹|Rs\.?|INR)\s?(\d[\d,]*(?:\.\d+)?)(?:\s?(lakh|lakhs|lac|crore|crores|cr|k)\b)?/gi;
const MULT = { lakh: 1e5, lakhs: 1e5, lac: 1e5, crore: 1e7, crores: 1e7, cr: 1e7, k: 1e3 };
const near = (a, b) => Math.abs(a - b) <= Math.max(1, Math.abs(b) * 0.03);

export function fixCalcText(answer) {
  const text = String(answer || '');
  const blocks = [...text.matchAll(/(^|\n)[ \t]*(?:#{1,6}[ \t]*)?```ui[^\n]*\n([\s\S]*?)\n[ \t]*```/g)];
  if (!blocks.length) return text;
  const known = [], money = [];
  for (const b of blocks) {
    let spec; try { spec = JSON.parse(b[2]); } catch { continue; }
    if (!spec || String(spec.type).toLowerCase() !== 'calculator') continue;
    const vars = {};
    for (const x of spec.inputs || []) if (x && x.id) { vars[x.id] = +x.value || +x.min || 0; known.push(vars[x.id]); }
    for (const o of spec.outputs || []) {
      let v; try { v = evalExpr(o.expr, vars); } catch { continue; }
      if (!isFinite(v)) continue;
      known.push(v);
      if (/₹|rs|inr/i.test(o.prefix || '')) money.push({ v, big: !!o.big, label: String(o.label || '') });
    }
  }
  if (!money.length) return text;
  const pick = money.find(m => m.big) || money[0];
  const fmt = '₹' + Math.round(pick.v).toLocaleString('en-IN');
  // Only sentences that name this output (e.g. "EMI") are touched, and only their first unexplained amount:
  // totals or interest the widget doesn't show stay as written.
  const words = pick.label.toLowerCase().match(/[a-z\u0900-\u097f]{3,}/g)?.filter(w => !/^(monthly|total|amount|your|the|per)$/.test(w)) || [];
  if (!words.length) return text;
  const fixSentence = (sn) => {
    if (!words.some(w => sn.toLowerCase().includes(w))) return sn;
    let done = false;
    return sn.replace(MONEY, (m, _c, num, unit) => {
      if (done) return m;
      const v = parseFloat(num.replace(/,/g, '')) * (unit ? MULT[unit.toLowerCase()] : 1);
      if (known.some(x => near(v, x))) return m;
      done = true; return fmt;
    });
  };
  return text.split(/(```[\s\S]*?```)/g).map((part, k) => k % 2 ? part : part.split(/(?<=[.!?\n।])/).map(fixSentence).join('')).join('');
}

// ChatGPT-style image cards: the model writes a short English photo search ("image": "OnePlus 13 phone"), the
// server looks up a real photo and fills in "img" before the answer is saved (AsyncImage resolved on the server).
const UI_BLOCK = /```(?:ui|intelligent-ui)\s*\n([\s\S]*?)```/g;
export async function resolveUiImages(text, find, { timeoutMs = 6000 } = {}) {
  const blocks = [...String(text || '').matchAll(UI_BLOCK)];
  if (!blocks.length) return text;
  const jobs = [];
  const specs = blocks.map((b) => {
    let spec; try { spec = JSON.parse(b[1]); } catch { return null; }
    if (!spec || !['cards', 'places', 'carousel'].includes(spec.type) || !Array.isArray(spec.items)) return null;
    for (const it of spec.items.slice(0, 8)) {
      const q = typeof it?.image === 'string' ? it.image.trim() : '';
      if (!q || it.img || /^https?:\/\//i.test(q)) continue;
      jobs.push(find(q.slice(0, 80), spec.type === 'places' ? 'specific' : 'generic').then((im) => { if (im) it.img = im; }).catch(() => {}));
    }
    return spec;
  });
  if (!jobs.length) return text;
  await Promise.race([Promise.all(jobs), new Promise(r => setTimeout(r, timeoutMs))]);
  let out = '', last = 0;
  blocks.forEach((b, i) => {
    out += text.slice(last, b.index);
    out += specs[i] ? '```ui\n' + JSON.stringify(specs[i]) + '\n```' : b[0];
    last = b.index + b[0].length;
  });
  return out + text.slice(last);
}

// Widgets the apps can draw. Models sometimes write a widget as a ```json block, or invent a name for one
// ("tic-tac-toe"); normalizeUi() turns those into the ```ui block the apps render instead of showing raw JSON.
export const UI_TYPES = new Set(['calculator', 'chart', 'compare', 'checklist', 'steps', 'quiz', 'stats', 'choices', 'recipe', 'places',
  'cards', 'carousel', 'timeline', 'table', 'flashcards', 'form', 'game', 'formulas', 'match', 'order', 'mindmap', 'fill']);
const GAME_ALIAS = /^(tictactoe|tictac|noughtsandcrosses|xo|xogame|zerokata|zerokaata|zerokatta|zerocross)$/;
export function normalizeSpec(spec) {
  if (!spec || typeof spec !== 'object' || Array.isArray(spec)) return null;
  const raw = String(spec.type || '').toLowerCase(), flat = raw.replace(/[^a-z]/g, '');
  if (GAME_ALIAS.test(flat)) return { type: 'game', game: 'tictactoe', title: spec.title || 'Tic-tac-toe', you: /^o$/i.test(spec.player || spec.you || '') ? 'O' : 'X', ...(spec.level ? { level: spec.level } : {}) };
  if (raw === 'game') return GAME_ALIAS.test(String(spec.game || 'tictactoe').toLowerCase().replace(/[^a-z]/g, '')) ? { ...spec, game: 'tictactoe' } : null;
  return UI_TYPES.has(raw) ? (raw === spec.type ? spec : { ...spec, type: raw }) : null;
}
/** End index (exclusive) of the JSON object starting at s[i] === '{', string-aware; -1 when it never closes. */
function objectEnd(s, i) {
  let depth = 0, str = false, esc = false;
  for (let k = i; k < s.length; k++) {
    const c = s[k];
    if (str) { if (esc) esc = false; else if (c === '\\') esc = true; else if (c === '"') str = false; continue; }
    if (c === '"') str = true; else if (c === '{') depth++; else if (c === '}' && --depth === 0) return k + 1;
  }
  return -1;
}
/** A widget written as bare JSON in the prose (no fence) becomes a proper ```ui block. Code blocks are left alone. */
export function fenceBareUi(answer) {
  const text = String(answer || '');
  if (!/(^|\n)[ \t]*\{\s*"type"\s*:/.test(text)) return text;
  return text.split(/(```[\s\S]*?(?:```|$))/g).map((part, k) => {
    if (k % 2) return part;
    let out = '', i = 0;
    for (;;) {
      const m = /(^|\n)([ \t]*)\{\s*"type"\s*:/g; m.lastIndex = i;
      const hit = m.exec(part); if (!hit) { out += part.slice(i); break; }
      const start = hit.index + hit[1].length + hit[2].length;
      const end = objectEnd(part, start);
      if (end < 0) { out += part.slice(i); break; }
      let spec = null; try { spec = normalizeSpec(JSON.parse(part.slice(start, end))); } catch {}
      if (!spec) { out += part.slice(i, end); i = end; continue; }
      const before = part.slice(i, hit.index + hit[1].length);
      out += before + (before && !before.endsWith('\n') ? '\n' : '') + '```ui\n' + JSON.stringify(spec) + '\n```' + (part[end] && part[end] !== '\n' ? '\n' : '');
      i = end;
    }
    return out;
  }).join('');
}
export function normalizeUi(answer) {
  const text = fenceBareUi(String(answer || ''));
  return text.replace(/```(ui|intelligent-ui|json|JSON|)[ \t]*\n(\s*\{[\s\S]*?\}\s*)\n[ \t]*```/g, (all, lang, body) => {
    let spec; try { spec = JSON.parse(body); } catch { return all; }
    const n = normalizeSpec(spec);
    if (!n) return all;
    if (/^(ui|intelligent-ui)$/.test(lang) && n === spec) return all;
    return '```ui\n' + JSON.stringify(n) + '\n```';
  });
}
