#!/usr/bin/env node
// @ts-check
// Replays a recorded agent trace as a readable timeline: every model call, tool call + result, recovery, pause and
// the final outcome, with timings and screenshot file names.
//   node bench/replay.js <trace dir | trace.jsonl>            timeline
//   node bench/replay.js <trace dir> --json                    machine-readable steps
//   node bench/replay.js <bench out dir> --list                list traces in a benchmark output folder
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const { readTrace } = require('../src/main/agent/trace');

const sec = (/** @type {number} */ ms) => (ms / 1000).toFixed(1).padStart(6) + 's';
const cut = (/** @type {any} */ s, n = 160) => { const t = String(s ?? '').replace(/\s+/g, ' ').trim(); return t.length > n ? t.slice(0, n - 1) + '…' : t; };
const argv = process.argv.slice(2);
const target = argv.find(a => !a.startsWith('--'));
if (!target) { console.error('usage: node bench/replay.js <trace dir> [--json] | <bench out dir> --list'); process.exit(2); }

if (argv.includes('--list')) {
  const root = fs.existsSync(path.join(target, 'traces')) ? path.join(target, 'traces') : target;
  for (const d of fs.readdirSync(root).sort()) {
    let s = null; try { s = JSON.parse(fs.readFileSync(path.join(root, d, 'summary.json'), 'utf8')); } catch { /* still running */ }
    console.log(`${d.padEnd(36)} ${(s?.status || '?').padEnd(8)} steps=${s?.metrics?.steps ?? '-'} ${s ? (s.ms / 1000).toFixed(1) + 's' : ''} ${s?.reason || ''}`);
  }
  process.exit(0);
}

const dir = /\.jsonl$/.test(target) ? path.dirname(target) : target;
const { events, summary } = readTrace(dir);
const steps = timeline(events);
if (argv.includes('--json')) { console.log(JSON.stringify({ summary, steps }, null, 2)); process.exit(0); }

for (const s of steps) console.log(`${sec(s.at)}  ${s.kind.padEnd(9)} ${s.text}`);
console.log('\n' + (summary ? `RESULT ${summary.status}${summary.reason ? ` (${summary.reason})` : ''} — steps ${summary.metrics?.steps ?? '-'}, model calls ${summary.metrics?.llmCalls ?? '-'}, tokens ${summary.metrics?.tokens ?? '-'}, ${(summary.ms / 1000).toFixed(1)}s` : 'RESULT unknown (no summary.json: the task was still running or the process died)'));

/** @param {any[]} evs */
function timeline(evs) {
  /** @type {{ at: number, kind: string, text: string }[]} */ const out = [];
  for (const e of evs) {
    const add = (/** @type {string} */ kind, /** @type {string} */ text) => out.push({ at: e.at ?? e.ms, kind, text });
    switch (e.type) {
      case 'task': add('task', cut(e.text, 300)); break;
      case 'llm_request': add('model', `request #${e.attempt + 1} (${e.messages} messages, ${e.chars} chars)`); break;
      case 'llm_response': add('model', `${e.provider} in ${e.ms}ms → ${e.tool_calls?.length ? e.tool_calls.map((/** @type {any} */ c) => `${c.function?.name}(${cut(c.function?.arguments, 80)})`).join(', ') : 'answer: ' + cut(e.content, 120)}`); break;
      case 'llm_error': add('model!', `attempt ${e.attempt + 1} failed after ${e.ms}ms: ${cut(e.error, 140)}`); break;
      case 'tool_call': add('tool', `#${e.step} ${e.name} ${cut(JSON.stringify(e.args), 120)} @ ${cut(e.url, 60)}`); break;
      case 'tool_result': add('result', `#${e.step} ${e.name} ${e.ms}ms ${e.shot ? `[${e.shot}] ` : ''}${e.typed != null ? `typed "${cut(e.typed, 40)}" ` : ''}→ ${cut(e.result, 160)}`); break;
      case 'recovery': add('recover', `${e.level} at step ${e.steps}`); break;
      case 'dialog': add('dialog', cut(e.message || JSON.stringify(e), 120)); break;
      case 'pause_for_user': add('pause', `waiting for the user (${e.kind})`); break;
      case 'wrap_up': add('wrap-up', cut(e.reason, 140)); break;
      case 'answer': add('answer', cut(e.text, 240)); break;
      case 'recovered_text_calls': add('model', `recovered ${e.n} tool call(s) printed as text`); break;
      case 'step': break; // UI progress lines; duplicated by tool events
      default: add(e.type, cut(JSON.stringify(e), 140));
    }
  }
  return out;
}
