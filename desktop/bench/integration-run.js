#!/usr/bin/env node
// @ts-check
// Runs bench/integration.js (browser tools vs. local fixtures, no AI) in Electron. Exit code 0 only if all pass.
'use strict';
const { spawn } = require('node:child_process');
const path = require('node:path');
const os = require('node:os');
const fixtures = require('./fixtures/server');
const electron = require('electron');

(async () => {
  const fx = await fixtures.start(0);
  const useXvfb = process.platform === 'linux' && !process.env.DISPLAY;
  const args = [...(useXvfb ? ['-a', '-s', '-screen 0 1280x960x24', String(electron)] : []), '--no-sandbox', path.join(__dirname, 'integration.js')];
  const env = { ...process.env, BENCH_URL: fx.url, BENCH_OUT: process.env.BENCH_OUT || path.join(os.tmpdir(), 'cairn-integration') };
  const code = await new Promise((resolve) => {
    const p = spawn(useXvfb ? 'xvfb-run' : String(electron), args, { env, stdio: ['ignore', 'pipe', 'pipe'] });
    p.stdout.on('data', d => process.stdout.write(d));
    p.stderr.on('data', d => { const s = String(d); if (/\[cairn-agent\]|Error|error:/.test(s) && !/dbus|Fontconfig|gpu|GPU|viz_main|bus\.cc|object_proxy|libva|VAAPI|sandbox/.test(s)) process.stderr.write(s); });
    p.on('exit', resolve);
  });
  await fx.close();
  process.exit(Number(code) || 0);
})();
