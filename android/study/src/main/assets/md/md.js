// Safe Markdown for Cairn Study (adapted from Cairn Chat): + [[wiki links]], clickable tasks, inline $math$. Everything is escaped first; only a fixed set of constructs becomes HTML.
// Supports headings, lists (nested), tables, quotes, rules, fenced code (highlight.js), math (KaTeX) and [n] citations.
(() => {
  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const site = (u) => { try { return new URL(u).hostname.replace(/^www\./, ''); } catch { return ''; } };
  const safeUrl = (u) => /^(https?:|mailto:)/i.test(u) ? u : '#';

  function tex(src, display) {
    try { return window.katex ? katex.renderToString(src, { displayMode: display, throwOnError: false, output: 'html', strict: 'ignore', trust: false }) : esc(src); }
    catch { return `<code>${esc(src)}</code>`; }
  }
  function code(body, lang) {
    lang = String(lang || '').trim().toLowerCase().split(/\s+/)[0];
    let html;
    try { html = window.hljs && lang && hljs.getLanguage(lang) ? hljs.highlight(body, { language: lang, ignoreIllegals: true }).value : esc(body); } catch { html = esc(body); }
    return `<div class="code"><div class="code-bar"><span>${esc(lang || 'text')}</span></div><pre><code class="hljs">${html}</code></pre></div>`;
  }

  // A widget written as bare JSON ({"type":"calculator",…} outside a fence) gets fenced so it renders instead of showing raw.
  function fenceBare(s) {
    if (!/(^|\n)[ \t]*\{\s*"type"\s*:/.test(s)) return s;
    let out = '', i = 0, fenced = false;
    while (i < s.length) {
      const nl = s.indexOf('\n', i), end = nl < 0 ? s.length : nl + 1, line = s.slice(i, end);
      if (/^[ \t]*(```|~~~)/.test(line)) { fenced = !fenced; out += line; i = end; continue; }
      if (!fenced && /^[ \t]*\{\s*"type"\s*:/.test(line)) {
        let d = 0, q = false, k = s.indexOf('{', i);
        for (; k < s.length; k++) { const c = s[k]; if (q) { if (c === '\\') k++; else if (c === '"') q = false; } else if (c === '"') q = true; else if (c === '{') d++; else if (c === '}' && --d === 0) break; }
        const body = s.slice(s.indexOf('{', i), Math.min(k + 1, s.length));
        out += '```ui\n' + body + (k < s.length ? '\n```\n' : ''); i = k + 1; if (s[i] === '\n') i++; continue;
      }
      out += line; i = end;
    }
    return out;
  }
  let taskN = 0;
  function render(src, opts = {}) {
    const sources = new Map((opts.sources || []).map(s => [Number(s.n), s]));
    const keep = opts._keep || []; // placeholders for code and math so inline rules never touch them
    const hold = (html) => `\u0000${keep.push(html) - 1}\u0000`;
    let s = String(src || '').replace(/\r/g, '').replace(/【(\d{1,2})(?:†[^】]*)?】/g, '[$1]');

    // Weak models sometimes write "## ```ui"; treat it as a normal fence.
    s = s.replace(/(^|\n)[ \t]*#{1,6}[ \t]*(```)/g, '$1$2');
    // Fenced code (an unclosed fence while streaming still renders as code).
    s = s.replace(/(^|\n)[ \t]*(```|~~~)([^\n`]*)\n([\s\S]*?)(?:\n[ \t]*\2[ \t]*(?=\n|$)|$)/g, (_, pre, _f, lang, body) => `${pre}${hold(code(body, lang))}`);
    // While streaming, close a half-written **bold** / `code` on the last line so raw markers never flash.
    if (opts.streaming) {
      s = s.replace(/(\n|^)[ \t]*\*{1,2}$/, '$1').replace(/\[[^\]\n]*$/, '');
      const last = s.slice(s.lastIndexOf('\n') + 1);
      if (((last.match(/\*\*/g) || []).length) % 2) s += '**';
      else if (((last.replace(/\u0000\d+\u0000/g, '').match(/`/g) || []).length) % 2) s += '`';
    }
    // Math: $$…$$, \[…\], \(…\). Single $ is left alone so prices like $5 and $10 stay text.
    s = s.replace(/\$\$([\s\S]+?)\$\$/g, (_, m) => hold(`<div class="math">${tex(m.trim(), true)}</div>`))
      .replace(/\\\[([\s\S]+?)\\\]/g, (_, m) => hold(`<div class="math">${tex(m.trim(), true)}</div>`))
      .replace(/\\\(([\s\S]+?)\\\)/g, (_, m) => hold(tex(m.trim(), false)))
      .replace(/(^|[^\\$\w])\$(?!\s)([^$\n]+?)(?<!\s)\$(?![\w$])/g, (_, pre, m) => pre + hold(tex(m, false)));

    const inline = (t) => {
      t = t.replace(/`([^`\n]+)`/g, (_, c) => hold(`<code>${esc(c)}</code>`));
      t = t.replace(/\[\[([^\]|\n]+)(?:\|([^\]\n]+))?\]\]/g, (_, ti, label) => hold(`<a class="wiki" data-t="${esc(ti.trim())}">${esc((label || ti).trim())}</a>`));
      t = t.replace(/==([^=\n]+)==/g, (_, h) => hold(`<mark>${esc(h)}</mark>`));
      t = esc(t)
        .replace(/\*\*\*([^*\n]+)\*\*\*/g, '<strong><em>$1</em></strong>')
        .replace(/\*\*([^\n]+?)\*\*/g, '<strong>$1</strong>')
        .replace(/__([^_\n]+)__/g, '<strong>$1</strong>')
        .replace(/(^|[^*\w])\*(?!\s)([^*\n]+?)\*(?!\w)/g, '$1<em>$2</em>')
        .replace(/~~([^~\n]+)~~/g, '<del>$1</del>')
        .replace(/!\[([^\]]*)\]\((https:\/\/[^\s)]+)\)/g, (_, alt, u) => hold(`<img class="md-img" src="${u}" alt="${alt}" loading="lazy" referrerpolicy="no-referrer">`))
        .replace(/\[([^\]]+)\]\(((?:https?:|mailto:)[^\s)]+)\)/g, (_, txt, u) => hold(`<a href="${safeUrl(u)}" target="_blank" rel="noopener noreferrer">${txt}</a>`))
        .replace(/(^|[\s(])(https?:\/\/[^\s<)\]]+[^\s<)\].,;:!?'"])/g, (_, p, u) => p + hold(`<a href="${u}" target="_blank" rel="noopener noreferrer">${u}</a>`));
      // Citations: [1], [1][2], [1, 3]
      t = t.replace(/\[(\d{1,2}(?:\s*,\s*\d{1,2})*)\]/g, (m, list) => {
        const ns = list.split(/\s*,\s*/).map(Number);
        if (!sources.size) return opts.streaming ? '' : m;
        return ns.map(n => { const c = sources.get(n); return c ? hold(`<a class="cite" href="${esc(safeUrl(c.url))}" target="_blank" rel="noopener noreferrer" data-n="${n}" title="${esc(c.title || '')}">${esc(site(c.url).replace(/\.(com|org|in|net|co\.in|gov\.in)$/, '') || n)}</a>`) : ''; }).join('');
      });
      return t;
    };

    const lines = s.split('\n');
    if (!opts._keep) taskN = 0;
    let html = '';
    let para = [];
    const flush = () => { if (para.length) { html += `<p>${para.map(inline).join('<br>')}</p>`; para = []; } };
    for (let i = 0; i < lines.length; i++) {
      const l = lines[i];
      let m;
      if (/^\u0000\d+\u0000\s*$/.test(l.trim())) { flush(); html += l.trim(); continue; }
      if (!l.trim()) { flush(); continue; }
      if ((m = l.match(/^\s{0,3}(#{1,6})\s+(.*?)\s*#*\s*$/))) { flush(); const n = Math.min(m[1].length + 1, 6); html += `<h${n}>${inline(m[2])}</h${n}>`; continue; }
      if (/^\s{0,3}([-*_])(\s*\1){2,}\s*$/.test(l)) { flush(); html += '<hr>'; continue; }
      if (/^\s*>/.test(l)) {
        flush(); const q = [];
        while (i < lines.length && /^\s*>/.test(lines[i])) q.push(lines[i++].replace(/^\s*>\s?/, ''));
        i--; html += `<blockquote>${render(q.join('\n'), { ...opts, _keep: keep })}</blockquote>`; continue;
      }
      if (/^\s*\|.*\|\s*$/.test(l) && i + 1 < lines.length && /^\s*\|?\s*:?-{2,}/.test(lines[i + 1])) {
        flush();
        const cells = (r) => r.trim().replace(/^\||\|$/g, '').split(/(?<!\\)\|/).map(c => c.trim());
        const align = cells(lines[i + 1]).map(c => (/^:-+:$/.test(c) ? 'center' : /-+:$/.test(c) ? 'right' : ''));
        const head = cells(l);
        let t = '<div class="table"><table><thead><tr>' + head.map((c, k) => `<th${align[k] ? ` style="text-align:${align[k]}"` : ''}>${inline(c)}</th>`).join('') + '</tr></thead><tbody>';
        i += 2;
        while (i < lines.length && /^\s*\|.*\|?\s*$/.test(lines[i]) && lines[i].includes('|')) { const r = cells(lines[i++]); t += '<tr>' + head.map((_, k) => `<td${align[k] ? ` style="text-align:${align[k]}"` : ''}>${inline(r[k] ?? '')}</td>`).join('') + '</tr>'; }
        i--; html += t + '</tbody></table></div>'; continue;
      }
      if (/^\s*([-*+•]|\d{1,3}[.)])\s+/.test(l)) {
        flush();
        // Collect the whole list (items, nested items and continuation lines), then build it recursively.
        const items = [];
        const lead = l.match(/^\s*/)[0].length; const isOl = /^\s*\d/.test(l);
        const same = (x) => /^\s*([-*+•]|\d{1,3}[.)])\s+/.test(x) && (x.match(/^\s*/)[0].length > lead || /^\s*\d/.test(x) === isOl);
        while (i < lines.length && (lines[i].trim() === '' ? (i + 1 < lines.length && same(lines[i + 1])) : (same(lines[i]) || (/^\s{2,}\S/.test(lines[i]) && !/^\s*([-*+•]|\d{1,3}[.)])\s+/.test(lines[i]))))) {
          if (lines[i].trim()) items.push(lines[i]); i++;
        }
        i--; html += list(items); continue;
      }
      para.push(l);
    }
    flush();

    function list(items) {
      const ind = (x) => x.match(/^\s*/)[0].replace(/\t/g, '    ').length;
      const base = ind(items[0]);
      const ordered = /^\s*\d/.test(items[0]);
      const start = ordered ? parseInt(items[0].trim(), 10) : 1;
      let out = ordered ? `<ol${start !== 1 ? ` start="${start}"` : ''}>` : '<ul>';
      let cur = null; let sub = [];
      const close = () => { if (cur !== null) { out += `<li>${cur}${sub.length ? list(sub) : ''}</li>`; } cur = null; sub = []; };
      for (const it of items) {
        const m = it.match(/^\s*([-*+•]|\d{1,3}[.)])\s+(.*)$/);
        if (m && ind(it) <= base + 1) { close(); const task = m[2].match(/^\[([ xX])\]\s+(.*)/); cur = task ? `<label class="task-item ${task[1] !== ' ' ? 'done' : ''}"><input type="checkbox" data-i="${taskN++}" ${task[1] !== ' ' ? 'checked' : ''}><span>${inline(task[2])}</span></label>` : inline(m[2]); }
        else if (m) sub.push(it);
        else if (cur !== null) { if (sub.length) sub.push(it); else cur += '<br>' + inline(it.trim()); }
      }
      close();
      return out + (ordered ? '</ol>' : '</ul>');
    }
    if (opts._keep) return html;
    // Put held fragments back (they may nest, so repeat).
    for (let k = 0; k < 3 && /\u0000\d+\u0000/.test(html); k++) html = html.replace(/\u0000(\d+)\u0000/g, (_, n) => keep[+n] ?? '');
    return html;
  }
  window.CairnMD = { render, esc, site };
})();
