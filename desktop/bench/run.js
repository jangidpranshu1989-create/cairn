#!/usr/bin/env node
// @ts-check
// One command for the end-to-end benchmark: starts the local fixture sites, runs every task in a real Cairn
// (Electron) N times, then prints a pass/fail table, success rate, average steps and time, and hangs.
//   node bench/run.js [--runs 3] [--only id,id] [--local] [--out dir]
'use strict';
const { spawn } = require('node:child_process');
const path = require('node:path');
const fs = require('node:fs');
const fixtures = require('./fixtures/server');

const argv = process.argv.slice(2);
const opt = (/** @type {string} */ k, /** @type {string} */ d) => { const i = argv.indexOf('--' + k); return i >= 0 ? argv[i + 1] : d; };
const RUNS = Number(opt('runs', '1'));
const OUT = path.resolve(opt('out', path.join(__dirname, 'out', new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19))));
const electron = require('electron'); // path to the binary when required from node

async function main() {
  const fx = await fixtures.start(Number(process.env.BENCH_PORT) || 0);
  fs.mkdirSync(OUT, { recursive: true });
  console.log(`fixtures: ${fx.url}  output: ${OUT}`);
  const all = [];
  for (let run = 1; run <= RUNS; run++) {
    const env = { ...process.env, BENCH_URL: fx.url, BENCH_OUT: OUT, BENCH_RUN: String(run), BENCH_ONLY: opt('only', ''), ...(argv.includes('--local') ? { BENCH_SKIP_REAL: '1' } : {}), CAIRN_AI: process.env.CAIRN_AI || 'free', CAIRN_TRACE_KEEP: '100000', CAIRN_SERVER: process.env.CAIRN_SERVER || 'https://cairn-cloud-zzhe.onrender.com' };
    const useXvfb = process.platform === 'linux' && !process.env.DISPLAY;
    const args = [...(useXvfb ? ['-a', '-s', '-screen 0 1280x960x24', String(electron)] : []), '--no-sandbox', path.join(__dirname, 'harness.js')];
    const code = await new Promise((resolve) => {
      const p = spawn(useXvfb ? 'xvfb-run' : String(electron), args, { env, stdio: ['ignore', 'pipe', 'pipe'] });
      p.stdout.on('data', d => process.stdout.write(d));
      p.stderr.on('data', d => { const s = String(d); if (!/dbus|Fontconfig|gpu_|GPU|viz_main|ERROR:bus|object_proxy|libva|VAAPI|sandbox/.test(s)) process.stderr.write(s); });
      p.on('exit', resolve);
    });
    const file = path.join(OUT, `run-${run}.json`);
    const res = fs.existsSync(file) ? JSON.parse(fs.readFileSync(file, 'utf8')) : [];
    if (code !== 0) console.log(`harness exited with code ${code}`);
    all.push(res);
    report(res, `Run ${run}`);
  }
  await fx.close();
  if (RUNS > 1) summary(all);
  fs.writeFileSync(path.join(OUT, 'summary.json'), JSON.stringify(all.map(stats), null, 2));
  const last = all[all.length - 1] || [];
  process.exit(last.length && stats(last).rate >= 0.95 && all.every(r => stats(r).hangs === 0) ? 0 : 1);
}

/** @param {any[]} res */
function stats(res) {
  const n = res.length; const pass = res.filter(r => r.pass).length;
  const avg = (/** @type {number[]} */ xs) => xs.length ? xs.reduce((a, b) => a + b, 0) / xs.length : 0;
  return { n, pass, rate: n ? pass / n : 0, avgSteps: avg(res.map(r => r.steps || 0)), avgSec: avg(res.map(r => r.ms / 1000)), hangs: res.filter(r => r.status === 'HANG').length,
    crashes: res.filter(r => r.status === 'CRASH').length, failed: res.filter(r => !r.pass).map(r => r.id) };
}
/** @param {any[]} res @param {string} title */
function report(res, title) {
  const pad = (/** @type {any} */ s, /** @type {number} */ n) => String(s).slice(0, n).padEnd(n);
  console.log(`\n${title}\n${pad('task', 26)} ${pad('kind', 16)} ${pad('result', 6)} ${pad('status', 8)} ${pad('steps', 5)} ${pad('time', 7)} note`);
  console.log('-'.repeat(100));
  for (const r of res) console.log(`${pad(r.id, 26)} ${pad(r.kind, 16)} ${pad(r.pass ? 'PASS' : 'FAIL', 6)} ${pad(r.status, 8)} ${pad(r.steps ?? '-', 5)} ${pad((r.ms / 1000).toFixed(1) + 's', 7)} ${r.why ? r.why.slice(0, 60) : ''}`);
  const s = stats(res);
  console.log('-'.repeat(100));
  console.log(`success ${s.pass}/${s.n} = ${(s.rate * 100).toFixed(1)}%   avg steps ${s.avgSteps.toFixed(1)}   avg time ${s.avgSec.toFixed(1)}s   hangs ${s.hangs}   crashes ${s.crashes}`);
}
/** @param {any[][]} all */
function summary(all) {
  console.log('\nAcross runs:');
  all.forEach((r, i) => { const s = stats(r); console.log(`  run ${i + 1}: ${(s.rate * 100).toFixed(1)}% (${s.pass}/${s.n}), hangs ${s.hangs}, avg steps ${s.avgSteps.toFixed(1)}, avg ${s.avgSec.toFixed(1)}s${s.failed.length ? ', failed: ' + s.failed.join(' ') : ''}`); });
}

main().catch(e => { console.error(e); process.exit(2); });
