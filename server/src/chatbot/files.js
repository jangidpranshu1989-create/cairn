// Real files from a chat: Word, PDF, Excel, PowerPoint, CSV, Markdown, HTML, JSON, plain text and code.
// The AI only writes a small spec (markdown, rows, slides). Bytes are rendered on download, so a conversation stores
// kilobytes, not megabytes, and every download is a fresh, valid file.
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { marked } from 'marked';

const FONT_DIR = path.join(path.dirname(fileURLToPath(import.meta.url)), '..', '..', 'assets', 'fonts');
export const FORMATS = {
  docx: { mime: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document', label: 'Word document' },
  pdf: { mime: 'application/pdf', label: 'PDF' },
  xlsx: { mime: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet', label: 'Excel workbook' },
  pptx: { mime: 'application/vnd.openxmlformats-officedocument.presentationml.presentation', label: 'PowerPoint deck' },
  csv: { mime: 'text/csv; charset=utf-8', label: 'CSV' },
  md: { mime: 'text/markdown; charset=utf-8', label: 'Markdown' },
  txt: { mime: 'text/plain; charset=utf-8', label: 'Text file' },
  html: { mime: 'text/html; charset=utf-8', label: 'HTML page' },
  json: { mime: 'application/json; charset=utf-8', label: 'JSON' },
  code: { mime: 'text/plain; charset=utf-8', label: 'Code file' },
};

export function safeName(name, format, title) {
  let base = String(name || title || 'cairn-file').replace(/\.[a-z0-9]{1,5}$/i, '').replace(/[^\p{L}\p{N} _.-]+/gu, ' ').trim().replace(/\s+/g, '-').slice(0, 80) || 'cairn-file';
  const ext = format === 'code' ? (String(name || '').match(/\.([a-z0-9]{1,6})$/i)?.[1] || 'txt') : format;
  return `${base}.${ext}`;
}

/** Validates and trims a create_file spec from the model. Throws with a message the model can act on. */
export function normalizeSpec(a) {
  const format = String(a.format || '').toLowerCase().replace(/^\./, '');
  const f = { word: 'docx', doc: 'docx', excel: 'xlsx', xls: 'xlsx', spreadsheet: 'xlsx', powerpoint: 'pptx', ppt: 'pptx', slides: 'pptx', markdown: 'md', text: 'txt' }[format] || format;
  if (!FORMATS[f]) throw new Error(`Unsupported format "${a.format}". Use one of: ${Object.keys(FORMATS).join(', ')}`);
  const spec = { format: f, title: String(a.title || '').slice(0, 200), name: safeName(a.filename, f, a.title) };
  const content = typeof a.content === 'string' ? a.content : a.content != null ? JSON.stringify(a.content, null, 2) : '';
  if (content.length > 400_000) throw new Error('File content is too long (max ~400k characters)');
  spec.content = content;
  if (f === 'xlsx' || f === 'csv') {
    let sheets = Array.isArray(a.sheets) ? a.sheets : null;
    if (!sheets && content) sheets = [{ name: 'Sheet1', ...csvToTable(content) }];
    if (!sheets?.length) throw new Error('A spreadsheet needs "sheets": [{ name, columns, rows }]');
    spec.sheets = sheets.slice(0, 12).map((s, i) => ({
      name: String(s.name || `Sheet${i + 1}`).replace(/[\\/?*[\]:]/g, ' ').slice(0, 31) || `Sheet${i + 1}`,
      columns: (Array.isArray(s.columns) ? s.columns : []).slice(0, 60).map(c => String(c ?? '')),
      rows: (Array.isArray(s.rows) ? s.rows : []).slice(0, 5000).map(r => (Array.isArray(r) ? r : Object.values(r || {})).slice(0, 60)),
    }));
  }
  if (f === 'pptx') {
    const slides = Array.isArray(a.slides) ? a.slides : null;
    if (!slides?.length) throw new Error('A deck needs "slides": [{ title, bullets, notes }]');
    spec.slides = slides.slice(0, 40).map(s => ({
      title: String(s.title || '').slice(0, 160), subtitle: String(s.subtitle || '').slice(0, 240),
      bullets: (Array.isArray(s.bullets) ? s.bullets : typeof s.bullets === 'string' ? s.bullets.split('\n') : []).map(b => String(b).replace(/^[-*•]\s*/, '')).filter(Boolean).slice(0, 10),
      notes: String(s.notes || '').slice(0, 2000),
      table: Array.isArray(s.table) ? s.table.slice(0, 14).map(r => (Array.isArray(r) ? r : []).slice(0, 8).map(c => String(c ?? ''))) : null,
      stat: s.stat ? { value: String(s.stat.value || '').slice(0, 20), label: String(s.stat.label || '').slice(0, 80) } : null,
    }));
  }
  if (!['xlsx', 'csv', 'pptx'].includes(f) && !content.trim()) throw new Error('The file has no content');
  return spec;
}

function csvToTable(text) {
  const rows = []; let row = [], cell = '', q = false;
  for (let i = 0; i < text.length; i++) {
    const c = text[i];
    if (q) { if (c === '"' && text[i + 1] === '"') { cell += '"'; i++; } else if (c === '"') q = false; else cell += c; }
    else if (c === '"') q = true;
    else if (c === ',') { row.push(cell); cell = ''; }
    else if (c === '\n' || c === '\r') { if (c === '\r' && text[i + 1] === '\n') i++; row.push(cell); rows.push(row); row = []; cell = ''; }
    else cell += c;
  }
  if (cell || row.length) { row.push(cell); rows.push(row); }
  const clean = rows.filter(r => r.some(x => String(x).trim()));
  return { columns: clean[0] || [], rows: clean.slice(1) };
}
const csvCell = (v) => { const s = String(v ?? ''); return /[",\n\r]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s; };
const num = (v) => (typeof v === 'number' ? v : typeof v === 'string' && /^-?\d{1,15}(\.\d+)?$/.test(v.trim().replace(/,/g, '')) && !/^0\d/.test(v.trim()) ? Number(v.trim().replace(/,/g, '')) : v);

/** Render a spec to { buffer, mime, name }. */
export async function render(spec) {
  const f = spec.format; const mime = FORMATS[f].mime; const name = spec.name;
  if (f === 'md' || f === 'txt' || f === 'json' || f === 'code') return { buffer: Buffer.from(spec.content, 'utf8'), mime, name };
  if (f === 'html') return { buffer: Buffer.from(/<html[\s>]/i.test(spec.content) ? spec.content : htmlDoc(spec.title || name, marked.parse(spec.content)), 'utf8'), mime, name };
  if (f === 'csv') { const s = spec.sheets[0]; return { buffer: Buffer.from('\uFEFF' + [s.columns, ...s.rows].filter(r => r.length).map(r => r.map(csvCell).join(',')).join('\r\n'), 'utf8'), mime, name }; }
  if (f === 'xlsx') return { buffer: await xlsx(spec), mime, name };
  if (f === 'docx') return { buffer: await docx(spec), mime, name };
  if (f === 'pdf') return { buffer: await pdf(spec), mime, name };
  if (f === 'pptx') return { buffer: await pptx(spec), mime, name };
  throw new Error('Unsupported format');
}

const escHtml = (s) => String(s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
function htmlDoc(title, body) {
  return `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>${escHtml(title)}</title>
<style>body{font:16px/1.65 system-ui,-apple-system,Segoe UI,Roboto,sans-serif;max-width:760px;margin:48px auto;padding:0 20px;color:#17150F;background:#FBFAF7}h1,h2,h3{line-height:1.2;letter-spacing:-.01em}table{border-collapse:collapse;width:100%}td,th{border:1px solid #ddd;padding:6px 10px;text-align:left}code{background:#f1ede6;padding:2px 5px;border-radius:4px}pre{background:#f1ede6;padding:14px;border-radius:8px;overflow:auto}blockquote{border-left:3px solid #B86E0A;margin:0;padding-left:14px;color:#555}</style></head><body>${body}</body></html>`;
}

// ---------- Inline markdown → runs ----------
function inlineRuns(tokens, style = {}) {
  const out = [];
  for (const t of tokens || []) {
    if (t.type === 'strong') out.push(...inlineRuns(t.tokens, { ...style, bold: true }));
    else if (t.type === 'em') out.push(...inlineRuns(t.tokens, { ...style, italics: true }));
    else if (t.type === 'del') out.push(...inlineRuns(t.tokens, { ...style, strike: true }));
    else if (t.type === 'codespan') out.push({ text: decode(t.text), ...style, code: true });
    else if (t.type === 'link') out.push(...inlineRuns(t.tokens, { ...style, link: t.href }));
    else if (t.type === 'br') out.push({ text: '\n', ...style });
    else if (t.tokens) out.push(...inlineRuns(t.tokens, style));
    else out.push({ text: decode(t.text ?? t.raw ?? ''), ...style });
  }
  return out;
}
const decode = (s) => String(s).replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&#39;/g, "'");

// ---------- Word ----------
async function docx(spec) {
  const D = await import('docx');
  const children = [];
  const runs = (tokens, base = {}) => inlineRuns(tokens, base).map(r => {
    const run = new D.TextRun({ text: r.text, bold: r.bold, italics: r.italics, strike: r.strike, font: r.code ? 'Consolas' : undefined, shading: r.code ? { type: D.ShadingType.CLEAR, fill: 'F1EDE6' } : undefined, color: r.link ? '1155CC' : undefined, underline: r.link ? {} : undefined, size: base.size });
    return r.link && /^https?:/.test(r.link) ? new D.ExternalHyperlink({ link: r.link, children: [run] }) : run;
  });
  if (spec.title && !/^#\s/.test(spec.content.trim())) children.push(new D.Paragraph({ heading: D.HeadingLevel.TITLE, children: [new D.TextRun(spec.title)] }));
  const HL = [D.HeadingLevel.HEADING_1, D.HeadingLevel.HEADING_1, D.HeadingLevel.HEADING_2, D.HeadingLevel.HEADING_3, D.HeadingLevel.HEADING_4, D.HeadingLevel.HEADING_5, D.HeadingLevel.HEADING_6];
  const walk = (tokens, level = 0) => {
    for (const t of tokens) {
      if (t.type === 'heading') children.push(new D.Paragraph({ heading: HL[t.depth] || D.HeadingLevel.HEADING_3, children: runs(t.tokens) }));
      else if (t.type === 'paragraph') children.push(new D.Paragraph({ children: runs(t.tokens), spacing: { after: 140 } }));
      else if (t.type === 'text') children.push(new D.Paragraph({ children: runs(t.tokens || [t]) }));
      else if (t.type === 'list') {
        t.items.forEach((it, i) => {
          const [first, ...rest] = it.tokens;
          const inl = first && (first.type === 'text' || first.type === 'paragraph') ? first.tokens || [first] : [];
          const prefix = it.task ? (it.checked ? '☑ ' : '☐ ') : '';
          children.push(new D.Paragraph({ children: [...(prefix ? [new D.TextRun(prefix)] : []), ...runs(inl)], ...(t.ordered ? { numbering: { reference: 'num', level: Math.min(level, 2), instance: tokens.indexOf(t) + level * 1000 } } : { bullet: { level: Math.min(level, 2) } }) }));
          const nested = (first && first.type !== 'text' && first.type !== 'paragraph') ? it.tokens : rest;
          walk(nested.filter(x => x.type === 'list' || x.type === 'paragraph'), level + 1);
        });
      } else if (t.type === 'code') {
        for (const line of t.text.split('\n')) children.push(new D.Paragraph({ children: [new D.TextRun({ text: line || ' ', font: 'Consolas', size: 19 })], shading: { type: D.ShadingType.CLEAR, fill: 'F4F1EC' }, spacing: { after: 0 } }));
        children.push(new D.Paragraph({ children: [] }));
      } else if (t.type === 'blockquote') {
        for (const p of t.tokens) if (p.tokens) children.push(new D.Paragraph({ children: runs(p.tokens, { italics: true }), indent: { left: 480 }, border: { left: { style: D.BorderStyle.SINGLE, size: 12, color: 'B86E0A', space: 8 } } }));
      } else if (t.type === 'table') {
        const cell = (c, head) => new D.TableCell({ children: [new D.Paragraph({ children: runs(c.tokens, head ? { bold: true } : {}) })], shading: head ? { type: D.ShadingType.CLEAR, fill: 'F1EDE6' } : undefined, margins: { top: 60, bottom: 60, left: 100, right: 100 } });
        children.push(new D.Table({ width: { size: 100, type: D.WidthType.PERCENTAGE }, rows: [new D.TableRow({ tableHeader: true, children: t.header.map(c => cell(c, true)) }), ...t.rows.map(r => new D.TableRow({ children: r.map(c => cell(c)) }))] }));
        children.push(new D.Paragraph({ children: [] }));
      } else if (t.type === 'hr') children.push(new D.Paragraph({ children: [], border: { bottom: { style: D.BorderStyle.SINGLE, size: 6, color: 'CCCCCC', space: 1 } } }));
    }
  };
  walk(marked.lexer(spec.content));
  const doc = new D.Document({
    creator: 'Cairn Chat', title: spec.title || spec.name,
    styles: { default: { document: { run: { font: 'Calibri', size: 22 } } } },
    numbering: { config: [{ reference: 'num', levels: [0, 1, 2].map(l => ({ level: l, format: [D.LevelFormat.DECIMAL, D.LevelFormat.LOWER_LETTER, D.LevelFormat.LOWER_ROMAN][l], text: `%${l + 1}.`, alignment: D.AlignmentType.START, style: { paragraph: { indent: { left: 720 * (l + 1), hanging: 360 } } } })) }] },
    sections: [{ children }],
  });
  return D.Packer.toBuffer(doc);
}

// ---------- PDF ----------
async function pdf(spec) {
  const { default: PDFDocument } = await import('pdfkit');
  const doc = new PDFDocument({ size: 'A4', margins: { top: 60, bottom: 60, left: 62, right: 62 }, info: { Title: spec.title || spec.name, Creator: 'Cairn Chat' }, bufferPages: true });
  // Noto Sans for Latin text, Noto Sans Devanagari for Hindi: each run is split by script so both render correctly.
  doc.registerFont('R', path.join(FONT_DIR, 'NotoSans-Regular.ttf'));
  doc.registerFont('B', path.join(FONT_DIR, 'NotoSans-Bold.ttf'));
  doc.registerFont('DR', path.join(FONT_DIR, 'NotoSansDevanagari-Regular.ttf'));
  doc.registerFont('DB', path.join(FONT_DIR, 'NotoSansDevanagari-Bold.ttf'));
  const chunks = []; doc.on('data', c => chunks.push(c));
  const done = new Promise(r => doc.on('end', r));
  const W = doc.page.width - 124;
  const ink = '#17150F', muted = '#6A665D', accent = '#B86E0A';
  const segs = (s) => String(s).split(/([\u0900-\u097F\u200C\u200D]+(?:[\s,.!?:;'"()-]+[\u0900-\u097F\u200C\u200D]+)*)/).filter(x => x !== '').map(t => ({ t, dev: /[\u0900-\u097F]/.test(t) }));
  // Writes styled runs as one flowing paragraph. runs: [{ text, bold, link, strike }]
  const flow = (rs, x, y, opts = {}) => {
    const parts = rs.flatMap(r => segs(r.text).map(sg => ({ ...r, text: sg.t, dev: sg.dev })));
    parts.forEach((r, i) => {
      doc.font((r.dev ? 'D' : '') + (r.bold ? 'B' : 'R')).fillColor(r.link ? '#1155CC' : opts.color || ink);
      const o = { continued: i < parts.length - 1, width: opts.width, link: r.link && /^https?:/.test(r.link) ? r.link : undefined, underline: !!r.link, strike: !!r.strike, lineGap: 2 };
      if (i === 0) doc.text(r.text, x, y, o); else doc.text(r.text, o);
    });
  };
  const write = (tokens, { size = 10.5, color = ink, indent = 0, gap = 6, baseBold = false } = {}) => {
    const rs = inlineRuns(tokens).map(r => ({ ...r, bold: r.bold || baseBold }));
    if (!rs.length) return;
    doc.fontSize(size);
    flow(rs, doc.page.margins.left + indent, undefined, { width: W - indent, color });
    doc.moveDown(gap / 12);
  };
  if (spec.title && !/^#\s/.test(spec.content.trim())) { doc.fontSize(22); flow([{ text: spec.title, bold: true }], 62, undefined, { width: W }); doc.moveDown(0.6); }
  const walk = (tokens, level = 0) => {
    for (const t of tokens) {
      if (doc.y > doc.page.height - 90) doc.addPage();
      if (t.type === 'heading') { doc.moveDown(t.depth <= 2 ? 0.5 : 0.3); write(t.tokens, { size: [0, 20, 15.5, 13, 11.5, 11, 11][t.depth], baseBold: true, gap: 4 }); if (t.depth === 1) { doc.moveTo(62, doc.y).lineTo(62 + W, doc.y).strokeColor(accent).lineWidth(1.2).stroke(); doc.moveDown(0.5); } }
      else if (t.type === 'paragraph' || t.type === 'text') write(t.tokens || [t], { gap: 8 });
      else if (t.type === 'list') t.items.forEach((it, i) => {
        const [first, ...rest] = it.tokens;
        const bullet = t.ordered ? `${(Number(t.start) || 1) + i}.` : level ? '–' : '•';
        const y = doc.y;
        doc.font('R').fontSize(10.5).fillColor(accent).text(bullet, 62 + level * 16, y, { width: 16 });
        doc.y = y;
        write(first?.tokens || (first ? [first] : []), { indent: level * 16 + 18, gap: 3 });
        walk(rest.filter(x => x.type === 'list'), level + 1);
      });
      else if (t.type === 'code') {
        doc.moveDown(0.2); const h = doc.font('R').fontSize(9).heightOfString(t.text, { width: W - 20 }) + 16;
        if (doc.y + h > doc.page.height - 60) doc.addPage();
        doc.roundedRect(62, doc.y, W, h, 6).fill('#F4F1EC');
        flow([{ text: t.text }], 72, doc.y + 8, { width: W - 20 }); doc.moveDown(0.8);
      } else if (t.type === 'blockquote') { for (const p of t.tokens) if (p.tokens) write(p.tokens, { color: muted, indent: 14, gap: 6 }); }
      else if (t.type === 'table') {
        const cols = t.header.length; const cw = W / cols; doc.moveDown(0.2);
        const row = (cells, head) => {
          const texts = cells.map(c => inlineRuns(c.tokens).map(r => r.text).join(''));
          doc.font(head ? 'B' : 'R').fontSize(9.5);
          const h = Math.max(...texts.map(s => doc.heightOfString(s, { width: cw - 10 }))) + 10;
          if (doc.y + h > doc.page.height - 60) doc.addPage();
          const y = doc.y;
          if (head) doc.rect(62, y, W, h).fill('#F1EDE6');
          texts.forEach((s, i) => { doc.fontSize(9.5); flow([{ text: s || ' ', bold: head }], 62 + i * cw + 5, y + 5, { width: cw - 10 }); });
          doc.moveTo(62, y + h).lineTo(62 + W, y + h).strokeColor('#DDD8CF').lineWidth(0.6).stroke();
          doc.y = y + h;
        };
        row(t.header, true); t.rows.forEach(r => row(r)); doc.x = 62; doc.moveDown(0.8);
      } else if (t.type === 'hr') { doc.moveDown(0.3); doc.moveTo(62, doc.y).lineTo(62 + W, doc.y).strokeColor('#DDD8CF').lineWidth(0.8).stroke(); doc.moveDown(0.6); }
    }
  };
  walk(marked.lexer(spec.content));
  const range = doc.bufferedPageRange();
  for (let i = 0; i < range.count; i++) { doc.switchToPage(i); doc.page.margins.bottom = 0; doc.font('R').fontSize(8).fillColor(muted).text(`${i + 1} / ${range.count}`, 62, doc.page.height - 40, { width: W, align: 'right', lineBreak: false }); }
  doc.end(); await done;
  return Buffer.concat(chunks);
}

// ---------- Excel ----------
async function xlsx(spec) {
  const { default: ExcelJS } = await import('exceljs');
  const wb = new ExcelJS.Workbook(); wb.creator = 'Cairn Chat'; wb.created = new Date();
  for (const s of spec.sheets) {
    const ws = wb.addWorksheet(s.name, { views: [{ state: 'frozen', ySplit: s.columns.length ? 1 : 0 }] });
    if (s.columns.length) {
      const hr = ws.addRow(s.columns);
      hr.eachCell(c => { c.font = { bold: true, color: { argb: 'FF17150F' } }; c.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: 'FFF1EDE6' } }; c.border = { bottom: { style: 'thin', color: { argb: 'FFB86E0A' } } }; });
    }
    for (const r of s.rows) ws.addRow(r.map(v => (typeof v === 'string' && v.startsWith('=') && v.length < 500 ? { formula: v.slice(1) } : num(v))));
    const n = Math.max(s.columns.length, ...s.rows.map(r => r.length), 1);
    for (let i = 1; i <= n; i++) {
      const lens = [s.columns[i - 1], ...s.rows.slice(0, 300).map(r => r[i - 1])].map(v => String(v ?? '').length);
      ws.getColumn(i).width = Math.min(60, Math.max(8, ...lens) + 2);
    }
    if (s.columns.length && s.rows.length) ws.autoFilter = { from: { row: 1, column: 1 }, to: { row: 1, column: n } };
  }
  return Buffer.from(await wb.xlsx.writeBuffer());
}

// ---------- PowerPoint ----------
async function pptx(spec) {
  const { default: PptxGenJS } = await import('pptxgenjs');
  const p = new PptxGenJS(); p.layout = 'LAYOUT_WIDE'; p.author = 'Cairn Chat'; p.title = spec.title || spec.name;
  const BG = '0F1013', INK = 'ECE9E2', MUTED = '9A978F', ACC = 'E9A23B', CARD = '1A1D24';
  const font = 'Calibri';
  spec.slides.forEach((s, i) => {
    const sl = p.addSlide(); sl.background = { color: BG };
    if (s.notes) sl.addNotes(s.notes);
    if (i === 0 && !s.bullets.length && !s.table) {
      sl.addShape(p.ShapeType.rect, { x: 0.7, y: 2.55, w: 0.12, h: 1.5, fill: { color: ACC }, line: { color: ACC } });
      sl.addText(s.title || spec.title, { x: 1.05, y: 2.3, w: 11, h: 1.3, fontFace: font, fontSize: 44, bold: true, color: INK });
      if (s.subtitle) sl.addText(s.subtitle, { x: 1.05, y: 3.55, w: 11, h: 0.8, fontFace: font, fontSize: 20, color: MUTED });
      return;
    }
    sl.addText(s.title, { x: 0.7, y: 0.45, w: 12, h: 0.9, fontFace: font, fontSize: 30, bold: true, color: INK });
    sl.addShape(p.ShapeType.rect, { x: 0.72, y: 1.32, w: 0.9, h: 0.06, fill: { color: ACC }, line: { color: ACC } });
    if (s.subtitle) sl.addText(s.subtitle, { x: 0.7, y: 1.45, w: 12, h: 0.5, fontFace: font, fontSize: 16, color: MUTED });
    const top = s.subtitle ? 2.1 : 1.7;
    if (s.table?.length) {
      const rows = s.table.map((r, ri) => r.map(c => ({ text: c, options: { bold: ri === 0, color: ri === 0 ? '17150F' : INK, fill: { color: ri === 0 ? ACC : ri % 2 ? CARD : '14161B' }, fontFace: font, fontSize: 13 } })));
      sl.addTable(rows, { x: 0.7, y: top, w: 11.9, border: { type: 'solid', pt: 0.5, color: '2A2D35' }, autoPage: false });
    } else if (s.stat?.value) {
      sl.addText(s.stat.value, { x: 0.7, y: top + 0.3, w: 5, h: 1.6, fontFace: font, fontSize: 72, bold: true, color: ACC });
      sl.addText(s.stat.label, { x: 0.7, y: top + 1.9, w: 5, h: 0.8, fontFace: font, fontSize: 18, color: MUTED });
      if (s.bullets.length) sl.addText(s.bullets.map(b => ({ text: b, options: { bullet: { code: '25CF' }, paraSpaceAfter: 10 } })), { x: 6.2, y: top, w: 6.4, h: 4.6, fontFace: font, fontSize: 18, color: INK, valign: 'top' });
    } else if (s.bullets.length) {
      sl.addText(s.bullets.map(b => ({ text: b, options: { bullet: { code: '25CF', indent: 22 }, paraSpaceAfter: 12 } })), { x: 0.75, y: top, w: 11.8, h: 7.0 - top - 0.6, fontFace: font, fontSize: s.bullets.length > 6 ? 17 : 20, color: INK, valign: 'top' });
    }
    sl.addText(`${i + 1}`, { x: 12.2, y: 6.95, w: 0.6, h: 0.35, fontFace: font, fontSize: 10, color: MUTED, align: 'right' });
  });
  return Buffer.from(await p.write({ outputType: 'nodebuffer' }));
}

// ---------- Reading uploads ----------
export async function pdfText(buffer) {
  const { extractText, getDocumentProxy } = await import('unpdf');
  const pdfDoc = await getDocumentProxy(new Uint8Array(buffer));
  const { text } = await extractText(pdfDoc, { mergePages: true });
  return String(text || '').replace(/[ \t]+\n/g, '\n').trim();
}
