// Turns any uploaded file (up to 100 MB) into something the AI can use.
// Images stay images (vision). Documents, sheets, slides, code and archives become text. Audio and video become a
// transcript (Whisper). Anything else is still accepted and described, so the AI knows what the user sent.
import fs from 'node:fs/promises';
import { config } from '../config.js';
import { transcribe } from '../providers.js';
import { pdfText } from './files.js';

export const MAX_UPLOAD = 100 * 1024 * 1024;
const MAX_AUDIO = 25 * 1024 * 1024; // Whisper's per-file limit
const MAX_TEXT = 80_000;
const VISION = /^image\/(png|jpe?g|webp|gif)$/;
const TEXTY = /\.(txt|md|markdown|csv|tsv|json|jsonl|xml|html?|css|scss|less|js|mjs|cjs|jsx|ts|tsx|vue|svelte|py|ipynb|java|kt|kts|gradle|c|cc|cpp|h|hpp|cs|go|rs|rb|php|swift|dart|lua|pl|sql|yaml|yml|toml|ini|cfg|conf|env|properties|log|sh|bash|zsh|bat|ps1|r|m|tex|bib|srt|vtt|svg|rtf|eml|ics|vcf|gitignore|dockerfile|makefile)$/i;
const AUDIO = /\.(mp3|m4a|aac|wav|ogg|oga|opus|flac|amr|3gp|weba|webm|wma)$/i;
const VIDEO = /\.(mp4|mov|m4v|mkv|avi|webm|3gp|wmv|flv)$/i;

export function humanSize(n) {
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(0)} KB`;
  return `${(n / 1024 / 1024).toFixed(1)} MB`;
}

/** What kind of file this is, for the chip icon in the apps. */
export function fileKind(name, mime) {
  if (/^image\//.test(mime)) return 'image';
  if (/^audio\//.test(mime) || AUDIO.test(name) && !/^video\//.test(mime)) return 'audio';
  if (/^video\//.test(mime) || VIDEO.test(name)) return 'video';
  if (/pdf$/.test(mime) || /\.pdf$/i.test(name)) return 'pdf';
  if (/\.(xlsx|xls|csv|tsv|ods)$/i.test(name)) return 'sheet';
  if (/\.(pptx|ppt|key|odp)$/i.test(name)) return 'slides';
  if (/\.(docx|doc|odt|rtf|pages)$/i.test(name)) return 'doc';
  if (/\.(zip|jar|apk|aar|tar|gz|tgz|rar|7z)$/i.test(name) || /zip|compressed|archive/.test(mime)) return 'archive';
  if (TEXTY.test(name) || /^text\//.test(mime) || /json|xml|javascript/.test(mime)) return 'code';
  return 'file';
}

const unxml = (s) => s.replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&apos;/g, "'").replace(/&#(\d+);/g, (_, n) => String.fromCodePoint(+n));

async function docxText(buf) {
  const { default: JSZip } = await import('jszip');
  const zip = await JSZip.loadAsync(buf);
  const xml = await zip.file('word/document.xml')?.async('string');
  if (!xml) return '';
  return unxml(xml.replace(/<w:tab\/>/g, '\t').replace(/<\/w:p>/g, '\n').replace(/<[^>]+>/g, ''));
}

async function pptxText(buf) {
  const { default: JSZip } = await import('jszip');
  const zip = await JSZip.loadAsync(buf);
  const slides = Object.keys(zip.files).filter(n => /^ppt\/slides\/slide\d+\.xml$/.test(n)).sort((a, b) => +a.match(/\d+/)[0] - +b.match(/\d+/)[0]);
  let out = '';
  for (const [i, n] of slides.entries()) {
    const xml = await zip.file(n).async('string');
    const parts = [...xml.matchAll(/<a:t>([^<]*)<\/a:t>/g)].map(m => unxml(m[1])).filter(Boolean);
    out += `# Slide ${i + 1}\n${parts.join('\n')}\n\n`;
    if (out.length > MAX_TEXT) break;
  }
  return out;
}

async function xlsxText(buf) {
  const { default: ExcelJS } = await import('exceljs');
  const wb = new ExcelJS.Workbook(); await wb.xlsx.load(buf);
  let text = '';
  wb.eachSheet(ws => {
    text += `# Sheet: ${ws.name}\n`;
    ws.eachRow({ includeEmpty: false }, (row) => {
      if (text.length < MAX_TEXT * 1.5) text += row.values.slice(1).map(v => (v && typeof v === 'object' ? (v.result ?? v.text ?? v.richText?.map(x => x.text).join('') ?? '') : v ?? '')).join(', ') + '\n';
    });
  });
  return text;
}

async function zipText(buf) {
  const { default: JSZip } = await import('jszip');
  const zip = await JSZip.loadAsync(buf);
  const entries = Object.values(zip.files).filter(f => !f.dir);
  let out = `Archive with ${entries.length} files:\n` + entries.slice(0, 300).map(f => `- ${f.name}`).join('\n') + (entries.length > 300 ? `\n… and ${entries.length - 300} more` : '') + '\n\n';
  for (const f of entries) {
    if (out.length > MAX_TEXT) break;
    if (!TEXTY.test(f.name) || /node_modules\/|\.min\./.test(f.name)) continue;
    const s = await f.async('string');
    if (s.length > 40_000 || /\u0000/.test(s.slice(0, 2000))) continue;
    out += `## ${f.name}\n${s}\n\n`;
  }
  return out;
}

/** Whisper with junk filtering. Returns '' for silence/noise. */
export async function speechToText(blob, filename, { language, prompt } = {}) {
  const r = await transcribe(blob, filename, config, language, prompt || 'Casual conversation in English, Hindi or Hinglish. Haan, nahi, acha, theek hai, bhai, kya, kaise.', true);
  return cleanTranscript(r);
}

const JUNK = /^(thank(s| you)( so much)?( for watching)?|you|bye|okay|subtitles? by.*|please subscribe.*|\.|…|धन्यवाद|शुक्रिया|amara\.org.*|(in )?(english|hindi|hinglish)( or (hindi|hinglish))*|casual conversation.*)[.!]?$/i;
export function cleanTranscript(r) {
  if (typeof r === 'string') return JUNK.test(r.trim()) ? '' : r.trim();
  const segs = Array.isArray(r?.segments) ? r.segments : null;
  let text = segs ? segs.filter(s => !(s.no_speech_prob > 0.85) && !(s.no_speech_prob > 0.6 && s.avg_logprob < -0.7) && !(s.compression_ratio > 2.6)).map(s => s.text).join('').trim() : String(r?.text || '').trim();
  if (JUNK.test(text)) text = '';
  return text;
}

let sharpLib;
async function sharp() { if (sharpLib === undefined) sharpLib = await import('sharp').then(m => m.default).catch(() => null); return sharpLib; }
/** Resizes an image for vision: longest side ≤ 1600 px, EXIF rotation applied, JPEG ~82 (PNG kept for small screenshots). */
export async function shrinkImage(data, mime = '') {
  const s = await sharp(); if (!s) return null;
  const img = s(data, { failOn: 'none', animated: false }).rotate();
  const m = await img.metadata();
  const big = Math.max(m.width || 0, m.height || 0);
  if (/png|webp/.test(mime) && data.length < 1.5 * 1024 * 1024 && big <= 1600) return { data, mime };
  if (/jpe?g/.test(mime) && data.length < 900 * 1024 && big <= 1600) return { data, mime: 'image/jpeg' };
  const out = await img.resize({ width: 1600, height: 1600, fit: 'inside', withoutEnlargement: true }).flatten({ background: '#ffffff' }).jpeg({ quality: 82, mozjpeg: true }).toBuffer();
  return { data: out, mime: 'image/jpeg' };
}

/**
 * Reads an uploaded file from disk (multer diskStorage) and returns what the chat needs:
 *   { kind: 'image', ... } for vision images, or { kind: 'text', text, note, fileKind, size } for everything else.
 */
export async function readUpload(f) {
  const name = String(f.originalname || 'file').slice(0, 140);
  const mime = String(f.mimetype || 'application/octet-stream');
  const size = f.size;
  const fk = fileKind(name, mime);
  const meta = { kind: 'text', name, size, fileKind: fk };
  const desc = `${name} (${fk === 'file' ? mime : fk}, ${humanSize(size)})`;
  const buf = () => fs.readFile(f.path);

  if (VISION.test(mime) || /^image\/(heic|heif|avif|bmp|tiff)$/.test(mime) || /\.(heic|heif|avif)$/i.test(name)) {
    // Phone photos are often 5-15 MB: shrink them (longest side 1600 px, JPEG) so vision models can read them fast.
    const small = await shrinkImage(await buf(), mime).catch(() => null);
    if (small) return { kind: 'image', name, mime: small.mime, size, fileKind: 'image', data: small.data };
    if (VISION.test(mime) && size <= 6 * 1024 * 1024) return { kind: 'image', name, mime, size, fileKind: 'image', data: await buf() };
    return { ...meta, text: '', note: `The user sent an image, ${desc}, that Cairn couldn't open. Ask them to send it as a JPG or PNG.` };
  }
  if (fk === 'audio' || fk === 'video') {
    if (!config.groqKey) return { ...meta, text: '', note: `The user sent ${desc}. Transcription isn't set up on this server, so you can't hear it.` };
    if (size > MAX_AUDIO) return { ...meta, text: '', note: `The user sent ${desc}. It is longer than Cairn can transcribe (25 MB limit), so you can't hear it. Ask them for a shorter clip or what it's about.` };
    const text = await speechToText(new Blob([await buf()], { type: mime }), name);
    return { ...meta, text, note: text ? `Transcript of ${fk === 'audio' ? 'the audio' : "the video's audio"}` : `The ${fk} has no clear speech.` };
  }
  let text = '';
  if (fk === 'pdf') text = await pdfText(await buf());
  else if (/\.docx$/i.test(name)) text = await docxText(await buf());
  else if (/\.pptx$/i.test(name)) text = await pptxText(await buf());
  else if (/\.xlsx$/i.test(name)) text = await xlsxText(await buf());
  else if (fk === 'archive' && /\.(zip|jar|apk|aar)$/i.test(name)) text = await zipText(await buf());
  else if (fk === 'code' || /^image\/svg/.test(mime)) {
    const b = await buf();
    text = b.subarray(0, 2_000_000).toString('utf8');
    if (/\u0000/.test(text.slice(0, 4000))) text = '';
  }
  text = String(text || '').replace(/\u0000/g, '').trim();
  if (!text) {
    const why = /^image\//.test(mime) ? 'an image in a format Cairn can\'t view' : fk === 'pdf' ? 'a scanned PDF without selectable text' : 'a file whose contents Cairn can\'t read directly';
    return { ...meta, text: '', note: `The user sent ${desc}: ${why}. Help with what you can from its name and ask what they need.` };
  }
  return { ...meta, text: text.slice(0, MAX_TEXT), truncated: text.length > MAX_TEXT };
}
