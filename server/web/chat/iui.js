// Intelligent UI for the web chat: ```ui blocks (one JSON object) become live widgets.
// Same spec as the Android app: calculator, chart, compare, checklist, steps, quiz, stats, choices, recipe, places,
// cards, timeline, table, flashcards, form. Everything interactive runs locally (no model call), like ChatGPT's.
(() => {
  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const TYPES = ['calculator', 'chart', 'compare', 'checklist', 'steps', 'quiz', 'stats', 'choices', 'recipe', 'places', 'cards', 'carousel', 'timeline', 'table', 'flashcards', 'form', 'game', 'formulas', 'match', 'order', 'mindmap', 'fill'];
  const COLORS = ['var(--agent)', '#14B8A6', '#F59E0B', '#EF4444', '#8B5CF6', '#22C55E', '#EC4899'];
  const str = (v) => typeof v === 'string' ? v : v && typeof v === 'object' ? (v.text || v.title || '') : v == null ? '' : String(v);
  const arr = (v) => Array.isArray(v) ? v : [];
  // Same rules as the server's normalizeSpec(): invented names for a widget ("tic-tac-toe") map to the real one.
  const GAME_ALIAS = /^(tictactoe|tictac|noughtsandcrosses|xo|xogame|zerokata|zerokaata|zerokatta|zerocross)$/;
  function normalize(s) {
    if (!s || typeof s !== 'object' || Array.isArray(s)) return null;
    const raw = String(s.type || '').toLowerCase(), flat = raw.replace(/[^a-z]/g, '');
    if (GAME_ALIAS.test(flat)) return { type: 'game', game: 'tictactoe', title: s.title || 'Tic-tac-toe', you: /^o$/i.test(s.player || s.you || '') ? 'O' : 'X', level: s.level };
    if (raw === 'game') return GAME_ALIAS.test(String(s.game || 'tictactoe').toLowerCase().replace(/[^a-z]/g, '')) ? { ...s, game: 'tictactoe' } : null;
    return TYPES.includes(raw) ? { ...s, type: raw } : null;
  }
  /** True when a ```json block is really a widget spec (so md.js draws it instead of showing raw JSON). */
  function isSpec(body) { const t = String(body || '').trim(); if (!t.startsWith('{')) return false; try { return !!normalize(JSON.parse(t)); } catch { return false; } }

  // Tic-tac-toe brain: minimax, with a little randomness on easier levels so the user can win.
  const LINES = [[0, 1, 2], [3, 4, 5], [6, 7, 8], [0, 3, 6], [1, 4, 7], [2, 5, 8], [0, 4, 8], [2, 4, 6]];
  const winner = (b) => { for (const l of LINES) if (b[l[0]] && b[l[0]] === b[l[1]] && b[l[1]] === b[l[2]]) return { p: b[l[0]], line: l }; return b.every(Boolean) ? { p: 'draw', line: [] } : null; };
  function best(b, ai, me) {
    const score = (bb, turn, depth) => { const w = winner(bb); if (w) return w.p === ai ? 10 - depth : w.p === me ? depth - 10 : 0;
      let v = turn === ai ? -99 : 99;
      for (let i = 0; i < 9; i++) if (!bb[i]) { bb[i] = turn; const x = score(bb, turn === ai ? me : ai, depth + 1); bb[i] = ''; v = turn === ai ? Math.max(v, x) : Math.min(v, x); }
      return v; };
    let top = -99, moves = [];
    for (let i = 0; i < 9; i++) if (!b[i]) { b[i] = ai; const x = score(b, me, 1); b[i] = ''; if (x > top) { top = x; moves = [i]; } else if (x === top) moves.push(i); }
    return moves[Math.floor(Math.random() * moves.length)];
  }

  // Safe arithmetic: + - * / % ^, parentheses, variables, a few functions. No eval.
  function evalExpr(src, vars) {
    const s = String(src || '').replace(/\*\*/g, '^').replace(/×/g, '*').replace(/÷/g, '/'); let i = 0;
    const ws = () => { while (i < s.length && /\s/.test(s[i])) i++; };
    const eat = (c) => { ws(); if (s[i] === c) { i++; return true; } return false; };
    const FN = { min: Math.min, max: Math.max, floor: Math.floor, ceil: Math.ceil, abs: Math.abs, sqrt: Math.sqrt, pow: Math.pow, log: Math.log10, log10: Math.log10, ln: Math.log, exp: Math.exp,
      round: (a, d) => d ? Math.round(a * 10 ** d) / 10 ** d : Math.round(a),
      sin: Math.sin, cos: Math.cos, tan: Math.tan, asin: Math.asin, acos: Math.acos, atan: Math.atan, atan2: Math.atan2, cbrt: Math.cbrt, hypot: Math.hypot, sign: Math.sign,
      sind: (a) => Math.sin(a * Math.PI / 180), cosd: (a) => Math.cos(a * Math.PI / 180), tand: (a) => Math.tan(a * Math.PI / 180),
      asind: (a) => Math.asin(a) / (Math.PI / 180), acosd: (a) => Math.acos(a) / (Math.PI / 180), atand: (a) => Math.atan(a) / (Math.PI / 180),
      rad: (a) => a * Math.PI / 180, deg: (a) => a / (Math.PI / 180) };
    function expr() { let v = term(); for (;;) { if (eat('+')) v += term(); else if (eat('-')) v -= term(); else return v; } }
    function term() { let v = unary(); for (;;) { if (eat('*')) v *= unary(); else if (eat('/')) v /= unary(); else if (eat('%')) v %= unary(); else return v; } }
    function unary() { return eat('-') ? -unary() : eat('+') ? unary() : power(); }
    function power() { const b = atom(); return eat('^') ? b ** unary() : b; }
    function atom() {
      ws();
      if (eat('(')) { const v = expr(); if (!eat(')')) throw Error('Missing )'); return v; }
      const m = /^(\d*\.?\d+(?:[eE][-+]?\d+)?)/.exec(s.slice(i)); if (m) { i += m[1].length; return parseFloat(m[1]); }
      const n = /^[A-Za-z_]\w*/.exec(s.slice(i)); if (!n) throw Error('Bad expression'); i += n[0].length;
      if (eat('(')) { const args = []; if (!eat(')')) { do args.push(expr()); while (eat(',')); if (!eat(')')) throw Error('Missing )'); }
        const f = FN[n[0].toLowerCase()]; if (!f) throw Error('Unknown ' + n[0]); return f(...args); }
      if (/^pi$/i.test(n[0])) return Math.PI; if (/^e$/i.test(n[0])) return Math.E;
      if (n[0] in vars) return vars[n[0]]; throw Error('Unknown ' + n[0]);
    }
    const v = expr(); ws(); if (i < s.length) throw Error('Unexpected ' + s[i]); return v;
  }
  function fmt(v, dec, pre = '', suf = '') {
    if (!isFinite(v)) return '—';
    const d = dec ?? (Math.abs(v) >= 100 || Number.isInteger(v) ? 0 : 2);
    const loc = /₹/.test(pre + suf) ? 'en-IN' : 'en-US';
    return pre + v.toLocaleString(loc, { maximumFractionDigits: d }) + (suf && /^[A-Za-z]/.test(suf) ? ' ' : '') + suf;
  }

  const W = {
    calculator(s, box) {
      const ins = arr(s.inputs).filter(x => x && x.id), outs = arr(s.outputs), vals = {};
      const step = (x) => +x.step > 0 ? +x.step : ((+x.max || 10) - (+x.min || 0)) / 100;
      box.insertAdjacentHTML('beforeend', ins.map(x => { vals[x.id] = +x.value || +x.min || 0;
        const max = +x.max > (+x.min || 0) ? +x.max : Math.max(vals[x.id] * 4, (+x.min || 0) + 10);
        return `<label class="iui-in"><span>${esc(x.label || x.id)}</span><b data-v="${esc(x.id)}"></b><input type="range" data-id="${esc(x.id)}" min="${+x.min || 0}" max="${max}" step="${step(x)}" value="${vals[x.id]}"></label>`; }).join('')
        + (outs.length ? `<div class="iui-out">${outs.map((o, k) => `<div class="${o.big ? 'big' : ''}"><span>${esc(o.label)}</span><b data-o="${k}"></b></div>`).join('')}</div>` : ''));
      const paint = () => {
        ins.forEach(x => { const st = step(x); box.querySelector(`[data-v="${CSS.escape(x.id)}"]`).textContent = fmt(vals[x.id], st < 1 ? (st < .1 ? 2 : 1) : 0, x.prefix || '', x.suffix || ''); });
        outs.forEach((o, k) => { let r; try { r = evalExpr(o.expr, vals); } catch { r = NaN; } box.querySelector(`[data-o="${k}"]`).textContent = fmt(r, o.decimals, o.prefix || '', o.suffix || ''); });
      };
      box.querySelectorAll('input[type=range]').forEach(r => r.oninput = () => { vals[r.dataset.id] = +r.value; paint(); });
      paint();
    },
    chart(s, box) {
      const labels = arr(s.labels).map(str);
      let series = arr(s.series).map(x => ({ name: str(x && x.name), values: arr(x && x.values).map(Number) })).filter(x => x.values.length);
      if (!series.length && Array.isArray(s.values)) series = [{ name: '', values: s.values.map(Number) }];
      if (!series.length) return;
      const kind = String(s.kind || s.chart || 'bar').toLowerCase(), Wd = 320, H = 150;
      if (kind === 'pie' || kind === 'donut') {
        const v = series[0].values, tot = v.reduce((a, b) => a + Math.max(b, 0), 0) || 1; let a0 = -Math.PI / 2;
        const arcs = v.map((x, k) => { const a1 = a0 + Math.max(x, 0) / tot * Math.PI * 2, r = 46, c = 60;
          const p = `M${c + r * Math.cos(a0)},${c + r * Math.sin(a0)} A${r},${r} 0 ${a1 - a0 > Math.PI ? 1 : 0} 1 ${c + r * Math.cos(a1)},${c + r * Math.sin(a1)}`; a0 = a1;
          return `<path d="${p}" fill="none" stroke="${COLORS[k % 7]}" stroke-width="24"/>`; }).join('');
        box.insertAdjacentHTML('beforeend', `<div class="iui-pie"><svg viewBox="0 0 120 120" width="120" height="120">${arcs}</svg><ul>${v.map((x, k) => `<li><i style="background:${COLORS[k % 7]}"></i>${esc(labels[k] || '#' + (k + 1))}<em>${Math.round(x / tot * 100)}%</em></li>`).join('')}</ul></div>`);
        return;
      }
      const all = series.flatMap(x => x.values), mx = Math.max(...all, 0) || 1, mn = Math.min(0, ...all), span = mx - mn || 1;
      const n = Math.max(labels.length, ...series.map(x => x.values.length)), slot = Wd / n, y = (v) => 6 + (H - 12) * (1 - (v - mn) / span);
      let g = [0, .5, 1].map(f => `<line x1="0" x2="${Wd}" y1="${6 + (H - 12) * f}" y2="${6 + (H - 12) * f}" stroke="var(--line-2)" vector-effect="non-scaling-stroke"/>`).join('');
      series.forEach((se, si) => {
        if (kind === 'line' || kind === 'area') {
          const pts = se.values.map((v, k) => `${slot * k + slot / 2},${y(v)}`);
          g += `<polyline points="${pts.join(' ')}" fill="none" stroke="${COLORS[si % 7]}" stroke-width="2.5" stroke-linejoin="round" stroke-linecap="round" vector-effect="non-scaling-stroke"/>` + pts.map(p => `<line x1="${p.split(',')[0]}" y1="${p.split(',')[1]}" x2="${p.split(',')[0]}" y2="${p.split(',')[1]}" stroke="${COLORS[si % 7]}" stroke-width="7" stroke-linecap="round" vector-effect="non-scaling-stroke"/>`).join('');
        } else {
          const grp = slot * .7, bw = grp / series.length;
          g += se.values.map((v, k) => { const t = y(Math.max(v, 0)), b = y(Math.min(v, 0)); return `<rect x="${slot * k + (slot - grp) / 2 + bw * si + bw * .08}" y="${Math.min(t, b)}" width="${bw * .84}" height="${Math.max(Math.abs(b - t), 1)}" rx="4" fill="${COLORS[si % 7]}"><title>${esc(labels[k] || '')}: ${fmt(v, null, '', s.unit || '')}</title></rect>`; }).join('');
        }
      });
      box.insertAdjacentHTML('beforeend', `<div class="iui-chart"><div class="iui-ax"><span>${fmt(mx, null, '', s.unit || '')}</span><span>${fmt((mx + mn) / 2)}</span><span>${fmt(mn)}</span></div><div><svg viewBox="0 0 ${Wd} ${H}" preserveAspectRatio="none">${g}</svg><div class="iui-xl">${Array.from({ length: n }, (_, k) => `<span>${esc(labels[k] || '')}</span>`).join('')}</div></div></div>`
        + (series.length > 1 || series[0].name ? `<div class="iui-leg">${series.map((x, k) => `<span><i style="background:${COLORS[k % 7]}"></i>${esc(x.name || 'Series ' + (k + 1))}</span>`).join('')}</div>` : ''));
    },
    compare(s, box) {
      box.insertAdjacentHTML('beforeend', `<div class="iui-cmp">${arr(s.items).map((it, k) => `<div><b>${esc(it.name)}</b>${it.tag ? `<em style="color:${COLORS[k % 7]}">${esc(it.tag)}</em>` : ''}${it.price ? `<strong>${esc(it.price)}</strong>` : ''}<ul>${arr(it.points).map(p => `<li>${esc(str(p))}</li>`).join('')}${arr(it.pros).map(p => `<li class="pro">${esc(str(p))}</li>`).join('')}${arr(it.cons).map(p => `<li class="con">${esc(str(p))}</li>`).join('')}</ul></div>`).join('')}</div>${s.verdict ? `<p class="iui-verdict">${esc(s.verdict)}</p>` : ''}`);
    },
    checklist(s, box) {
      const items = arr(s.items).map(str).filter(Boolean);
      box.insertAdjacentHTML('beforeend', `<small class="iui-prog"></small><div class="iui-bar"><i></i></div>${items.map((t, k) => `<label class="iui-chk"><input type="checkbox" data-k="${k}"><span>${esc(t)}</span></label>`).join('')}`);
      const upd = () => { const d = box.querySelectorAll('.iui-chk input:checked').length; box.querySelector('.iui-prog').textContent = `${d} of ${items.length} done`; box.querySelector('.iui-bar i').style.width = (items.length ? d / items.length * 100 : 0) + '%'; };
      box.querySelectorAll('.iui-chk input').forEach(c => c.onchange = upd); upd();
    },
    steps(s, box) {
      box.insertAdjacentHTML('beforeend', `<ol class="iui-steps">${arr(s.items).map(x => typeof x === 'object' && x ? x : { title: str(x) }).map(x => `<li><b>${esc(x.title)}${x.time ? `<em>${esc(x.time)}</em>` : ''}</b>${x.detail ? `<p>${esc(x.detail)}</p>` : ''}</li>`).join('')}</ol>`);
    },
    quiz(s, box) {
      const qs = arr(s.questions), picked = {};
      box.insertAdjacentHTML('beforeend', qs.map((q, qi) => `<div class="iui-q" data-q="${qi}"><b>${qi + 1}. ${esc(q.q || q.question)}</b>${arr(q.options).map((o, oi) => `<button type="button" data-o="${oi}"><span>${String.fromCharCode(65 + oi)}</span>${esc(str(o))}</button>`).join('')}<p hidden>${esc(q.explain || '')}</p></div>`).join('') + '<strong class="iui-score"></strong>');
      box.querySelectorAll('.iui-q').forEach(el => el.querySelectorAll('button').forEach(b => b.onclick = () => {
        const qi = +el.dataset.q; if (qi in picked) return; picked[qi] = +b.dataset.o; const ans = +qs[qi].answer;
        el.querySelectorAll('button').forEach(x => { x.disabled = true; x.classList.add(+x.dataset.o === ans ? 'right' : +x.dataset.o === picked[qi] ? 'wrong' : 'dim'); });
        const p = el.querySelector('p'); if (p.textContent) p.hidden = false;
        if (Object.keys(picked).length === qs.length) box.querySelector('.iui-score').textContent = `Score: ${qs.filter((q, k) => picked[k] === +q.answer).length} / ${qs.length}`;
      }));
    },
    stats(s, box) { box.insertAdjacentHTML('beforeend', `<div class="iui-stats">${arr(s.items).map(x => `<div><span>${esc(x.label)}</span><b>${esc(x.value)}</b>${x.note ? `<small>${esc(x.note)}</small>` : ''}</div>`).join('')}</div>`); },
    choices(s, box) {
      box.insertAdjacentHTML('beforeend', `${s.prompt ? `<b class="iui-prompt">${esc(s.prompt)}</b>` : ''}<div class="iui-choices">${arr(s.options).map(str).filter(Boolean).map(o => `<button type="button" data-c="${esc(o)}">${esc(o)}</button>`).join('')}</div>`);
      box.querySelectorAll('[data-c]').forEach(b => b.onclick = () => { if (!window.CairnUI.send) return; box.querySelectorAll('[data-c]').forEach(x => x.disabled = true); b.classList.add('on'); window.CairnUI.send(b.dataset.c); });
    },
    recipe(s, box) {
      const base = Math.max(1, +s.servings || 2); let n = base;
      const ings = arr(s.ingredients).map(x => typeof x === 'object' && x ? x : { item: str(x) });
      const qty = (q) => { if (!isFinite(+q) || q === '' || q == null) return ''; const v = +q * n / base; const r = v >= 10 ? Math.round(v) : Math.round(v * 4) / 4;
        const w = Math.floor(r), f = r - w, fr = { 0.25: '¼', 0.5: '½', 0.75: '¾' }[f.toFixed(2) * 1] || (f ? f.toFixed(2).replace(/0+$/, '') : '');
        return (w || !fr ? w : '') + (fr && w ? ' ' : '') + (fr || ''); };
      box.insertAdjacentHTML('beforeend', `<div class="iui-rh">${s.time ? `<span class="iui-pill">${esc(s.time)}</span>` : ''}<div class="iui-stepper"><button type="button" data-d="-1" aria-label="Fewer servings">−</button><b></b><button type="button" data-d="1" aria-label="More servings">+</button></div></div>
        <ul class="iui-ing">${ings.map((x, k) => `<li style="--i:${k}"><label><input type="checkbox"><span><b data-q="${k}"></b> ${esc(x.unit || '')} ${esc(x.item || x.name || '')}</span></label></li>`).join('')}</ul>
        ${arr(s.steps).length ? `<ol class="iui-steps iui-rsteps">${arr(s.steps).map((x, k) => `<li style="--i:${k}"><p>${esc(str(x))}</p></li>`).join('')}</ol>` : ''}`);
      const paint = () => { box.querySelector('.iui-stepper b').textContent = `${n} serving${n > 1 ? 's' : ''}`; ings.forEach((x, k) => { box.querySelector(`[data-q="${k}"]`).textContent = qty(x.qty ?? x.amount); }); };
      box.querySelectorAll('.iui-stepper button').forEach(b => b.onclick = () => { n = Math.min(50, Math.max(1, n + +b.dataset.d)); paint(); });
      paint();
    },
    places(s, box) {
      box.insertAdjacentHTML('beforeend', `<div class="iui-rail">${arr(s.items).map((x, k) => {
        const q = encodeURIComponent([x.name, x.area || x.city].filter(Boolean).join(', '));
        return `<a class="iui-card" style="--i:${k}" href="https://www.google.com/maps/search/?api=1&query=${q}" target="_blank" rel="noopener noreferrer">${img(x)}<div class="iui-cb"><b>${esc(x.name)}</b>${x.area ? `<small>${esc(x.area)}</small>` : ''}<div class="iui-meta">${x.rating ? `<span>★ ${esc(x.rating)}</span>` : ''}${x.price ? `<span>${esc(x.price)}</span>` : ''}</div>${x.note ? `<p>${esc(x.note)}</p>` : ''}<em>Open in Maps ↗</em></div></a>`; }).join('')}</div>`);
    },
    cards(s, box) {
      box.insertAdjacentHTML('beforeend', `<div class="iui-rail">${arr(s.items).map((x, k) => `<${x.url ? `a href="${esc(/^https?:/i.test(x.url) ? x.url : '#')}" target="_blank" rel="noopener noreferrer"` : 'div'} class="iui-card" style="--i:${k}">${img(x)}<div class="iui-cb">${x.badge ? `<span class="iui-badge">${esc(x.badge)}</span>` : ''}<b>${esc(x.title || x.name)}</b>${x.subtitle ? `<small>${esc(x.subtitle)}</small>` : ''}${x.price ? `<strong>${esc(x.price)}</strong>` : ''}${arr(x.points).length ? `<ul>${arr(x.points).slice(0, 4).map(p => `<li>${esc(str(p))}</li>`).join('')}</ul>` : ''}</div></${x.url ? 'a' : 'div'}>`).join('')}</div>`);
    },
    timeline(s, box) {
      box.insertAdjacentHTML('beforeend', `<ol class="iui-tl">${arr(s.items).map((x, k) => `<li style="--i:${k}"><span>${esc(x.date || x.time || '')}</span><b>${esc(x.title || str(x))}</b>${x.detail ? `<p>${esc(x.detail)}</p>` : ''}</li>`).join('')}</ol>`);
    },
    table(s, box) {
      const cols = arr(s.columns).map(str); let rows = arr(s.rows).map(r => arr(r).map(str)); let by = -1, dir = 1;
      const num = (v) => { const m = String(v).replace(/[,₹$€£]/g, '').match(/-?\d+(\.\d+)?/); return m ? +m[0] : NaN; };
      const paint = () => {
        box.querySelector('.iui-tbl')?.remove();
        box.insertAdjacentHTML('beforeend', `<div class="iui-tbl"><table><thead><tr>${cols.map((c, k) => `<th data-k="${k}">${esc(c)}${by === k ? (dir > 0 ? ' ↑' : ' ↓') : ''}</th>`).join('')}</tr></thead><tbody>${rows.map((r, i) => `<tr style="--i:${i}">${cols.map((_, k) => `<td>${esc(r[k] ?? '')}</td>`).join('')}</tr>`).join('')}</tbody></table></div>`);
        box.querySelectorAll('th').forEach(th => th.onclick = () => { const k = +th.dataset.k; dir = by === k ? -dir : 1; by = k;
          rows = [...rows].sort((a, b) => { const x = num(a[k]), y = num(b[k]); return (isNaN(x) || isNaN(y) ? String(a[k]).localeCompare(String(b[k])) : x - y) * dir; }); paint(); });
      };
      paint();
    },
    flashcards(s, box) {
      // Study mode: flip, grade yourself (Know it / Again), hints, examples, pronunciation, shuffle, and a score at the end.
      const all = arr(s.cards).filter(c => c && (c.front || c.q)).map(c => ({ front: str(c.front || c.q), back: str(c.back || c.a), hint: str(c.hint || ''), example: str(c.example || ''), say: str(c.say || ''), lang: str(c.lang || s.lang || '') }));
      if (!all.length) return;
      let deck = all.slice(), i = 0, known = new Set(), again = new Set();
      box.insertAdjacentHTML('beforeend', `<div class="iui-fbar"><i></i></div><div class="iui-fstat"><span class="ok">✓ <b>0</b></span><small></small><span class="no">↺ <b>0</b></span></div>
        <div class="iui-flash" tabindex="0" role="button" aria-label="Flip card"><div class="iui-face front"></div><div class="iui-face back"></div></div>
        <div class="iui-fhint"></div>
        <div class="iui-fnav"><button type="button" data-a="prev" aria-label="Previous">‹</button><button type="button" class="again" data-a="again">Again</button><button type="button" class="know" data-a="know">Know it</button><button type="button" data-a="next" aria-label="Next">›</button></div>
        <div class="iui-ftools"><button type="button" data-a="shuffle">Shuffle</button><button type="button" data-a="hint">Hint</button><button type="button" data-a="say">Listen</button></div>
        <div class="iui-fdone" hidden></div>`);
      const f = box.querySelector('.iui-flash'), done = box.querySelector('.iui-fdone'), hintEl = box.querySelector('.iui-fhint');
      const speak = (c) => { try { const u = new SpeechSynthesisUtterance(c.front); if (c.lang) u.lang = c.lang; speechSynthesis.cancel(); speechSynthesis.speak(u); } catch {} };
      const paint = () => {
        const c = deck[i]; f.classList.remove('flip'); hintEl.textContent = ''; hintEl.hidden = true;
        f.querySelector('.front').innerHTML = `<div><b>${esc(c.front)}</b>${c.say ? `<em>/${esc(c.say)}/</em>` : ''}</div>`;
        f.querySelector('.back').innerHTML = `<div><span>${esc(c.back)}</span>${c.example ? `<small>“${esc(c.example)}”</small>` : ''}</div>`;
        box.querySelector('.iui-fstat small').textContent = `${i + 1} / ${deck.length} · tap to flip`;
        box.querySelector('.iui-fstat .ok b').textContent = known.size; box.querySelector('.iui-fstat .no b').textContent = again.size;
        box.querySelector('.iui-fbar i').style.width = `${(known.size + again.size) / all.length * 100}%`;
        box.querySelector('[data-a=hint]').hidden = !c.hint; box.querySelector('[data-a=say]').hidden = !(window.speechSynthesis);
      };
      const finish = () => {
        const pct = Math.round(known.size / all.length * 100);
        f.hidden = true; hintEl.hidden = true; box.querySelectorAll('.iui-fnav,.iui-ftools,.iui-fstat').forEach(x => x.hidden = true); done.hidden = false;
        done.innerHTML = `<div class="ring" style="--p:${pct}"><b>${pct}%</b></div><p>${known.size} of ${all.length} known</p><div>${again.size ? `<button type="button" data-a="review">Review ${again.size} missed</button>` : ''}<button type="button" data-a="restart">Restart</button></div>`;
      };
      const restart = (cards) => { deck = cards; i = 0; if (cards === all) { known = new Set(); again = new Set(); } else cards.forEach(c => again.delete(c)); f.hidden = false; done.hidden = true; box.querySelectorAll('.iui-fnav,.iui-ftools,.iui-fstat').forEach(x => x.hidden = false); paint(); };
      const grade = (ok) => { const c = deck[i]; (ok ? known : again).add(c); (ok ? again : known).delete(c); if (i + 1 >= deck.length) finish(); else { i++; paint(); } };
      const flip = () => f.classList.toggle('flip');
      f.onclick = flip;
      f.onkeydown = (e) => { if (e.key === ' ' || e.key === 'Enter') { e.preventDefault(); flip(); } else if (e.key === 'ArrowRight') grade(true); else if (e.key === 'ArrowLeft') grade(false); };
      let x0 = null; f.addEventListener('pointerdown', e => { x0 = e.clientX; }); f.addEventListener('pointerup', e => { if (x0 != null && Math.abs(e.clientX - x0) > 60) { e.stopPropagation(); grade(e.clientX > x0); } x0 = null; });
      box.addEventListener('click', (e) => {
        const a = e.target.closest('button[data-a]')?.dataset.a; if (!a) return;
        if (a === 'prev') { i = (i - 1 + deck.length) % deck.length; paint(); } else if (a === 'next') { i = (i + 1) % deck.length; paint(); }
        else if (a === 'know') grade(true); else if (a === 'again') grade(false);
        else if (a === 'shuffle') { deck = deck.slice().sort(() => Math.random() - .5); i = 0; paint(); }
        else if (a === 'hint') { hintEl.textContent = deck[i].hint; hintEl.hidden = false; }
        else if (a === 'say') speak(deck[i]);
        else if (a === 'review') restart(all.filter(c => again.has(c)));
        else if (a === 'restart') restart(all);
      });
      paint();
    },
    form(s, box) {
      const fields = arr(s.fields).filter(x => x && x.id), vals = {};
      box.insertAdjacentHTML('beforeend', `<form class="iui-form">${fields.map((x, k) => { vals[x.id] = x.value ?? '';
        const opts = arr(x.options).map(str);
        if (x.kind === 'chips' || (opts.length && opts.length <= 5 && x.kind !== 'select')) return `<div class="iui-fld" style="--i:${k}"><span>${esc(x.label || x.id)}</span><div class="iui-choices">${opts.map(o => `<button type="button" data-f="${esc(x.id)}" data-c="${esc(o)}">${esc(o)}</button>`).join('')}</div></div>`;
        if (opts.length) return `<label class="iui-fld" style="--i:${k}"><span>${esc(x.label || x.id)}</span><select data-f="${esc(x.id)}">${opts.map(o => `<option>${esc(o)}</option>`).join('')}</select></label>`;
        return `<label class="iui-fld" style="--i:${k}"><span>${esc(x.label || x.id)}</span><input data-f="${esc(x.id)}" type="${x.kind === 'number' ? 'number' : 'text'}" value="${esc(x.value ?? '')}" placeholder="${esc(x.placeholder || '')}"></label>`;
      }).join('')}<button class="iui-submit" type="submit">${esc(s.submit || 'Send')}</button></form>`);
      const form = box.querySelector('form');
      form.querySelectorAll('select[data-f]').forEach(el => { vals[el.dataset.f] = el.value; });
      form.querySelectorAll('button[data-f]').forEach(b => b.onclick = () => { form.querySelectorAll(`button[data-f="${CSS.escape(b.dataset.f)}"]`).forEach(x => x.classList.remove('on')); b.classList.add('on'); vals[b.dataset.f] = b.dataset.c; });
      form.onsubmit = (e) => {
        e.preventDefault();
        form.querySelectorAll('input[data-f],select[data-f]').forEach(el => { vals[el.dataset.f] = el.value.trim(); });
        const tpl = String(s.template || '');
        const text = tpl ? tpl.replace(/\{(\w+)\}/g, (_, k) => vals[k] || '—') : fields.map(x => `${x.label || x.id}: ${vals[x.id] || '—'}`).join('\n');
        if (!window.CairnUI.send) return;
        form.querySelectorAll('input,select,button').forEach(x => x.disabled = true);
        window.CairnUI.send(text);
      };
    },
  };
  W.game = function (s, box) {
    const me = s.you === 'O' ? 'O' : 'X', ai = me === 'X' ? 'O' : 'X';
    const skill = { easy: 0.35, medium: 0.75, hard: 1 }[String(s.level || 'medium').toLowerCase()] ?? 0.75;
    const score = { me: 0, ai: 0, draw: 0 }; let b, over, round = 0, busy = false;
    box.insertAdjacentHTML('beforeend', `<div class="iui-ttt"><div class="iui-ttt-status" aria-live="polite"></div><div class="iui-ttt-grid">${Array.from({ length: 9 }, (_, i) => `<button type="button" data-i="${i}" aria-label="Cell ${i + 1}"></button>`).join('')}</div><div class="iui-ttt-foot"><small></small><button type="button" class="iui-ttt-again">Play again</button></div></div>`);
    const cells = [...box.querySelectorAll('.iui-ttt-grid button')], status = box.querySelector('.iui-ttt-status');
    const paint = (msg) => {
      cells.forEach((c, i) => { c.textContent = b[i]; c.className = b[i] ? 'on ' + (b[i] === me ? 'me' : 'ai') : ''; c.disabled = !!b[i] || over || busy; });
      status.textContent = msg; box.querySelector('.iui-ttt-foot small').textContent = `You ${score.me} · Cairn ${score.ai} · Draw ${score.draw}`;
    };
    const end = () => { const w = winner(b); if (!w) return false; over = true;
      if (w.p === me) score.me++; else if (w.p === ai) score.ai++; else score.draw++;
      paint(w.p === me ? 'You win. Nice one' : w.p === ai ? 'Cairn wins this round' : "It's a draw");
      w.line.forEach(i => cells[i].classList.add('win')); return true; };
    const aiMove = () => { busy = true; paint('Cairn is thinking…');
      setTimeout(() => { busy = false; const free = b.map((v, i) => v ? -1 : i).filter(i => i >= 0);
        const i = Math.random() < skill ? best(b, ai, me) : free[Math.floor(Math.random() * free.length)];
        b[i] = ai; if (!end()) paint('Your turn'); }, 420); };
    const start = () => { b = Array(9).fill(''); over = false; round++; if (round % 2 === 0) aiMove(); else paint(`Your turn — you're ${me}`); };
    cells.forEach(c => c.onclick = () => { const i = +c.dataset.i; if (b[i] || over || busy) return; b[i] = me; if (!end()) aiMove(); });
    box.querySelector('.iui-ttt-again').onclick = start;
    start();
  };

  // Formula sheet: search, collapsible groups, and "try it" sliders that run the formula locally.
  W.formulas = function (s, box) {
    const groups = arr(s.groups).filter(g => g && arr(g.items).length);
    if (!groups.length) return;
    const nf = (v, d) => isFinite(v) ? v.toLocaleString(undefined, { maximumFractionDigits: d ?? (Math.abs(v) >= 100 ? 0 : 2) }) : '—';
    box.insertAdjacentHTML('beforeend', `<input class="iui-fsearch" type="search" placeholder="Search formulas">${groups.map((g, gi) => `<details class="iui-fgroup" ${gi < 2 ? 'open' : ''}><summary>${esc(g.name || 'Formulas')}<small>${arr(g.items).length}</small></summary>${arr(g.items).map((x, k) => `
      <div class="iui-fx" data-g="${gi}" data-k="${k}" data-q="${esc((str(x.name) + ' ' + str(x.f) + ' ' + str(g.name)).toLowerCase())}">
        <div class="iui-fxh"><span>${esc(x.name || '')}</span>${arr(x.inputs).length && x.expr ? '<button type="button" class="iui-try">Try it</button>' : ''}</div>
        <div class="iui-fxf">${esc(x.f || x.formula || '')}</div>
        ${x.note ? `<small>${esc(x.note)}</small>` : ''}${x.example ? `<div class="iui-fxe">${esc(x.example)}</div>` : ''}
        <div class="iui-fxt" hidden>${arr(x.inputs).filter(i => i && i.id).map(i => `<label class="iui-in"><span>${esc(i.label || i.id)}</span><b></b><input type="range" data-id="${esc(i.id)}" min="${+i.min || 0}" max="${+i.max || 100}" step="${+i.step || ((+i.max || 100) - (+i.min || 0) > 20 ? 1 : 0.1)}" value="${+i.value || 0}"></label>`).join('')}<div class="iui-fxr"><span>${esc(x.result || 'Result')}</span><b></b></div></div>
      </div>`).join('')}</details>`).join('')}<div class="iui-wait iui-fnone" hidden>No formula matches.</div>`);
    const run = (el) => {
      const x = arr(groups[+el.dataset.g].items)[+el.dataset.k], vars = {};
      el.querySelectorAll('input[data-id]').forEach(r => { vars[r.dataset.id] = +r.value; r.previousElementSibling.textContent = nf(+r.value, 2); });
      let v; try { v = evalExpr(x.expr, vars); } catch { v = NaN; }
      el.querySelector('.iui-fxr b').textContent = nf(v, x.decimals) + (x.unit ? ' ' + x.unit : '');
    };
    box.querySelectorAll('.iui-fx').forEach(el => {
      el.querySelector('.iui-try')?.addEventListener('click', (e) => { const t = el.querySelector('.iui-fxt'); t.hidden = !t.hidden; e.target.textContent = t.hidden ? 'Try it' : 'Hide'; run(el); });
      el.querySelectorAll('input[data-id]').forEach(r => r.oninput = () => run(el));
    });
    box.querySelector('.iui-fsearch').oninput = (e) => {
      const q = e.target.value.trim().toLowerCase(); let any = false;
      box.querySelectorAll('.iui-fgroup').forEach(g => { let n = 0; g.querySelectorAll('.iui-fx').forEach(x => { const ok = !q || x.dataset.q.includes(q); x.hidden = !ok; if (ok) n++; }); g.hidden = !n; if (q && n) g.open = true; any ||= n > 0; });
      box.querySelector('.iui-fnone').hidden = any;
    };
  };
  const shuffle = (a) => { const b = a.slice(); for (let i = b.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [b[i], b[j]] = [b[j], b[i]]; } return b; };
  // Match the pairs: tap a left tile, then its partner on the right.
  W.match = function (s, box) {
    const pairs = arr(s.pairs).filter(p => p && p.left && p.right).slice(0, 10).map((p, i) => ({ i, l: str(p.left), r: str(p.right) }));
    if (pairs.length < 2) return;
    let pick = null, done = new Set(), tries = 0;
    const paint = () => {
      const right = shuffle(pairs);
      box.querySelector('.iui-mgrid').innerHTML = `<div>${pairs.map(p => `<button type="button" data-s="l" data-i="${p.i}">${esc(p.l)}</button>`).join('')}</div><div>${right.map(p => `<button type="button" data-s="r" data-i="${p.i}">${esc(p.r)}</button>`).join('')}</div>`;
    };
    box.insertAdjacentHTML('beforeend', `<div class="iui-prog">Tap a term, then its match</div><div class="iui-mgrid"></div><div class="iui-mfoot"><small></small><button type="button" class="iui-mre">Play again</button></div>`);
    const status = () => { box.querySelector('.iui-mfoot small').textContent = done.size === pairs.length ? `All ${pairs.length} matched in ${tries} tries` : `${done.size} / ${pairs.length} matched`; };
    box.querySelector('.iui-mgrid').addEventListener('click', (e) => {
      const b = e.target.closest('button'); if (!b || b.classList.contains('done')) return;
      if (!pick || pick.dataset.s === b.dataset.s) { pick?.classList.remove('on'); pick = b; b.classList.add('on'); return; }
      tries++;
      if (pick.dataset.i === b.dataset.i) { [pick, b].forEach(x => { x.classList.remove('on'); x.classList.add('done'); x.disabled = true; }); done.add(b.dataset.i); }
      else { const a = pick; [a, b].forEach(x => x.classList.add('bad')); setTimeout(() => [a, b].forEach(x => x.classList.remove('bad', 'on')), 550); }
      pick = null; status();
    });
    box.querySelector('.iui-mre').onclick = () => { done = new Set(); tries = 0; pick = null; paint(); status(); };
    paint(); status();
  };
  // Put in order: move items up/down, then check.
  W.order = function (s, box) {
    const items = arr(s.items).map(str).filter(Boolean).slice(0, 10);
    if (items.length < 2) return;
    let cur = shuffle(items.map((t, i) => ({ t, i }))); if (cur.every((x, k) => x.i === k)) cur.reverse();
    let checked = false;
    box.insertAdjacentHTML('beforeend', `${s.prompt ? `<div class="iui-prompt">${esc(s.prompt)}</div>` : ''}<ol class="iui-olist"></ol><div class="iui-mfoot"><small></small><button type="button" class="iui-ocheck">Check order</button></div>`);
    const list = box.querySelector('.iui-olist');
    const paint = () => {
      list.innerHTML = cur.map((x, k) => `<li class="${checked ? (x.i === k ? 'right' : 'wrong') : ''}"><span>${esc(x.t)}</span><button type="button" data-m="-1" data-k="${k}" aria-label="Move up" ${k === 0 ? 'disabled' : ''}>↑</button><button type="button" data-m="1" data-k="${k}" aria-label="Move down" ${k === cur.length - 1 ? 'disabled' : ''}>↓</button></li>`).join('');
      const ok = cur.filter((x, k) => x.i === k).length;
      box.querySelector('.iui-mfoot small').textContent = checked ? (ok === cur.length ? 'Perfect order' : `${ok} of ${cur.length} in the right place`) : 'Use the arrows to reorder';
      box.querySelector('.iui-ocheck').textContent = checked && ok !== cur.length ? 'Show answer' : checked ? 'Shuffle again' : 'Check order';
    };
    list.addEventListener('click', (e) => { const b = e.target.closest('button[data-m]'); if (!b) return; const k = +b.dataset.k, j = k + +b.dataset.m; [cur[k], cur[j]] = [cur[j], cur[k]]; checked = false; paint(); });
    box.querySelector('.iui-ocheck').onclick = (e) => {
      const t = e.target.textContent;
      if (t === 'Show answer') cur = items.map((t, i) => ({ t, i }));
      else if (t === 'Shuffle again') { cur = shuffle(cur); checked = false; return paint(); }
      checked = true; paint();
    };
    paint();
  };
  // Mind map: the topic in the middle, branches you can open.
  W.mindmap = function (s, box) {
    const br = arr(s.branches).filter(b => b && b.name).slice(0, 8);
    if (!br.length) return;
    box.insertAdjacentHTML('beforeend', `<div class="iui-mm"><div class="iui-mmc">${esc(s.center || s.title || '')}</div><div class="iui-mmb">${br.map((b, k) => `
      <button type="button" class="iui-mmn" style="--h:${(k * 360 / br.length + 210) % 360}" aria-expanded="false"><b>${esc(b.name)}</b>${b.detail ? `<small>${esc(b.detail)}</small>` : ''}
      ${arr(b.children).length ? `<span class="iui-mmk" hidden>${arr(b.children).map(c => `<i>${esc(str(c))}</i>`).join('')}</span>` : ''}</button>`).join('')}</div></div><small class="iui-prog">Tap a branch to open it</small>`);
    box.querySelectorAll('.iui-mmn').forEach(n => n.onclick = () => { const k = n.querySelector('.iui-mmk'); if (!k) return; k.hidden = !k.hidden; n.setAttribute('aria-expanded', String(!k.hidden)); n.classList.toggle('open', !k.hidden); });
  };
  // Fill in the blanks: tap an option (or type), see the explanation.
  W.fill = function (s, box) {
    const items = arr(s.items).filter(x => x && x.text && x.answer).slice(0, 10);
    if (!items.length) return;
    let score = 0, answered = 0;
    const norm = (v) => String(v).toLowerCase().replace(/[^\p{L}\p{N}]+/gu, '');
    box.insertAdjacentHTML('beforeend', `${items.map((x, k) => { const parts = str(x.text).split(/_{2,}/); const opts = arr(x.options).map(str);
      return `<div class="iui-fl" data-k="${k}"><p>${esc(parts[0])}<span class="iui-blank">&nbsp;</span>${esc(parts.slice(1).join('____'))}</p>
        ${opts.length ? `<div class="iui-choices">${shuffle(opts).map(o => `<button type="button" data-o="${esc(o)}">${esc(o)}</button>`).join('')}</div>` : `<form class="iui-flf"><input placeholder="Your answer"><button>Check</button></form>`}
        <small hidden></small></div>`; }).join('')}<div class="iui-score"></div>`);
    const answer = (el, val) => {
      if (el.dataset.done) return; el.dataset.done = '1'; answered++;
      const x = items[+el.dataset.k], ok = norm(val) === norm(x.answer); if (ok) score++;
      const blank = el.querySelector('.iui-blank'); blank.textContent = str(x.answer); blank.classList.add(ok ? 'right' : 'wrong');
      el.querySelectorAll('button[data-o]').forEach(b => { b.disabled = true; if (norm(b.dataset.o) === norm(x.answer)) b.classList.add('on'); else if (b.dataset.o === val) b.classList.add('bad'); });
      el.querySelectorAll('.iui-flf input,.iui-flf button').forEach(i => i.disabled = true);
      const ex = el.querySelector('small'); ex.textContent = (ok ? '✓ ' : `✗ You said “${val}”. `) + str(x.explain || ''); ex.hidden = false;
      if (answered === items.length) box.querySelector('.iui-score').textContent = `Score: ${score} / ${items.length}`;
    };
    box.querySelectorAll('.iui-fl').forEach(el => {
      el.querySelectorAll('button[data-o]').forEach(b => b.onclick = () => answer(el, b.dataset.o));
      const f = el.querySelector('.iui-flf'); if (f) f.onsubmit = (e) => { e.preventDefault(); const v = f.querySelector('input').value.trim(); if (v) answer(el, v); };
    });
  };
  W.carousel = W.cards;
  function img(x) {
    const src = typeof x.img === 'string' && /^https:\/\//.test(x.img) ? x.img : '';
    return `<div class="iui-img${src ? '' : ' ph'}">${src ? `<img src="${esc(src)}" alt="" loading="lazy" referrerpolicy="no-referrer" onload="this.parentNode.classList.add('in')" onerror="this.parentNode.classList.add('ph');this.remove()">` : ''}</div>`;
  }

  // Finished widgets are kept by spec, so repaints (new tokens, follow-up chips) reuse the same live element: what
  // the user ticked, typed or slid stays, and entry animations play once.
  const built = new Map();
  function hydrate(root, streaming) {
    root.querySelectorAll('.iui[data-spec]:not([data-done])').forEach(el => {
      const keep = built.get(el.dataset.spec);
      if (keep && keep !== el) { el.replaceWith(keep); return; }
    });
    root.querySelectorAll('.iui[data-spec]:not([data-done])').forEach(el => {
      let s; try { s = normalize(JSON.parse(el.dataset.spec)); } catch { s = null; }
      const type = s && s.type;
      if (!s || !TYPES.includes(type)) {
        if (streaming) { el.innerHTML = '<div class="iui-wait">Building an interactive view…</div>'; return; }
        el.outerHTML = `<div class="code"><div class="code-bar"><span>json</span><button class="copy-code" type="button">Copy</button></div><pre><code class="hljs">${esc(el.dataset.spec)}</code></pre></div>`; return;
      }
      el.dataset.done = '1'; el.innerHTML = ''; el.classList.add('iui-' + type, 'iui-enter');
      built.set(el.dataset.spec, el); if (built.size > 60) built.delete(built.keys().next().value);
      const title = type !== 'choices' && (s.title || '');
      if (title) el.insertAdjacentHTML('beforeend', `<div class="iui-title">${esc(title)}</div>`);
      try { W[type](s, el); } catch (e) { el.insertAdjacentHTML('beforeend', `<small class="iui-wait">Couldn't draw this view.</small>`); }
    });
  }
  window.CairnUI = { hydrate, evalExpr, isSpec, send: null };
})();
