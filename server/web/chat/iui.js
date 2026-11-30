// Intelligent UI for the web chat: ```ui blocks (one JSON object) become live widgets.
// Same spec as the Android app: calculator, chart, compare, checklist, steps, quiz, stats, choices, recipe, places,
// cards, timeline, table, flashcards, form. Everything interactive runs locally (no model call), like ChatGPT's.
(() => {
  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const TYPES = ['calculator', 'chart', 'compare', 'checklist', 'steps', 'quiz', 'stats', 'choices', 'recipe', 'places', 'cards', 'carousel', 'timeline', 'table', 'flashcards', 'form'];
  const COLORS = ['var(--agent)', '#14B8A6', '#F59E0B', '#EF4444', '#8B5CF6', '#22C55E', '#EC4899'];
  const str = (v) => typeof v === 'string' ? v : v && typeof v === 'object' ? (v.text || v.title || '') : v == null ? '' : String(v);
  const arr = (v) => Array.isArray(v) ? v : [];

  // Safe arithmetic: + - * / % ^, parentheses, variables, a few functions. No eval.
  function evalExpr(src, vars) {
    const s = String(src || '').replace(/\*\*/g, '^').replace(/×/g, '*').replace(/÷/g, '/'); let i = 0;
    const ws = () => { while (i < s.length && /\s/.test(s[i])) i++; };
    const eat = (c) => { ws(); if (s[i] === c) { i++; return true; } return false; };
    const FN = { min: Math.min, max: Math.max, floor: Math.floor, ceil: Math.ceil, abs: Math.abs, sqrt: Math.sqrt, pow: Math.pow, log: Math.log10, log10: Math.log10, ln: Math.log, exp: Math.exp,
      round: (a, d) => d ? Math.round(a * 10 ** d) / 10 ** d : Math.round(a) };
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
      const cards = arr(s.cards).filter(c => c && (c.front || c.q)); let i = 0;
      if (!cards.length) return;
      box.insertAdjacentHTML('beforeend', `<div class="iui-flash" tabindex="0" role="button" aria-label="Flip card"><div class="iui-face front"></div><div class="iui-face back"></div></div><div class="iui-fnav"><button type="button" data-d="-1" aria-label="Previous">‹</button><small></small><button type="button" data-d="1" aria-label="Next">›</button></div>`);
      const f = box.querySelector('.iui-flash');
      const paint = () => { f.classList.remove('flip'); f.querySelector('.front').textContent = str(cards[i].front || cards[i].q); f.querySelector('.back').textContent = str(cards[i].back || cards[i].a); box.querySelector('.iui-fnav small').textContent = `${i + 1} / ${cards.length} · tap to flip`; };
      f.onclick = () => f.classList.toggle('flip'); f.onkeydown = (e) => { if (e.key === ' ' || e.key === 'Enter') { e.preventDefault(); f.classList.toggle('flip'); } };
      box.querySelectorAll('.iui-fnav button').forEach(b => b.onclick = () => { i = (i + +b.dataset.d + cards.length) % cards.length; paint(); });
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
      let s; try { s = JSON.parse(el.dataset.spec); } catch { s = null; }
      const type = s && String(s.type || '').toLowerCase();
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
  window.CairnUI = { hydrate, evalExpr, send: null };
})();
