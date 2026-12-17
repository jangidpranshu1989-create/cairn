// @ts-check
// Observability for agent tasks: a structured log (JSON lines) and a replayable per-task trace.
//
// <dir>/agent.log                      one JSON object per line, all tasks (rotated at 5 MB)
// <dir>/traces/<taskId>/trace.jsonl    every event of one task: task, llm request/response, tool call/result, recovery…
// <dir>/traces/<taskId>/step-007.jpg   screenshot of the agent tab after each step
// <dir>/traces/<taskId>/summary.json   final status, reason, metrics
//
// Everything goes through the Redactor first, so typed passwords/OTPs, card numbers and tokens never hit the disk.
// `bench/replay.js` reads a trace back: it prints the timeline, or re-runs the task feeding the recorded model replies.
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const { Redactor } = require('./redact');

const MAX_LOG = 5 * 1024 * 1024;

class Logger {
  /** @param {string} [dir] */
  constructor(dir) { this.dir = dir || ''; this.file = dir ? path.join(dir, 'agent.log') : ''; this.redactor = new Redactor(); }
  /** @param {'debug'|'info'|'warn'|'error'} level @param {string} msg @param {Record<string, any>} [data] */
  write(level, msg, data = {}) {
    const line = JSON.stringify({ t: new Date().toISOString(), level, msg, ...this.redactor.value(data) });
    if (process.env.CAIRN_DEBUG || level === 'error') process.stderr.write('[cairn-agent] ' + line + '\n');
    if (!this.file) return;
    try {
      fs.mkdirSync(this.dir, { recursive: true });
      try { if (fs.statSync(this.file).size > MAX_LOG) fs.renameSync(this.file, this.file + '.1'); } catch { /* no log yet */ }
      fs.appendFileSync(this.file, line + '\n');
    } catch (e) { process.stderr.write(`[cairn-agent] log write failed: ${/** @type {Error} */ (e).message}\n`); }
  }
  /** @param {string} m @param {any} [d] */ info(m, d) { this.write('info', m, d); }
  /** @param {string} m @param {any} [d] */ warn(m, d) { this.write('warn', m, d); }
  /** @param {string} m @param {any} [d] */ error(m, d) { this.write('error', m, d); }
  /** @param {string} m @param {any} [d] */ debug(m, d) { if (process.env.CAIRN_DEBUG) this.write('debug', m, d); }
}

class Tracer {
  /**
   * @param {{ dir?: string, taskId?: string, redactor?: Redactor, screenshots?: boolean, keep?: number, logger?: Logger }} [o]
   */
  constructor({ dir = '', taskId, redactor, screenshots = true, keep = 40, logger } = {}) {
    this.taskId = taskId || new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19) + '-' + Math.random().toString(36).slice(2, 6);
    this.root = dir ? path.join(dir, 'traces') : '';
    this.dir = this.root ? path.join(this.root, this.taskId) : '';
    this.redactor = redactor || new Redactor();
    this.screenshots = screenshots && !!this.dir;
    this.logger = logger;
    this.t0 = Date.now();
    /** @type {any[]} */ this.events = [];
    if (this.dir) {
      try { fs.mkdirSync(this.dir, { recursive: true }); prune(this.root, keep); }
      catch (e) { this.logger?.warn('trace dir unavailable', { error: /** @type {Error} */ (e).message }); this.dir = ''; this.screenshots = false; }
    }
  }
  /** @param {string} type @param {Record<string, any>} [data] */
  event(type, data = {}) {
    // `at` = ms since the task started (event fields like `ms` are durations and never overwrite it).
    const ev = { ...this.redactor.value(data), type, at: Date.now() - this.t0 };
    this.events.push(ev);
    if (this.dir) { try { fs.appendFileSync(path.join(this.dir, 'trace.jsonl'), JSON.stringify(ev) + '\n'); } catch (e) { this.logger?.warn('trace write failed', { error: /** @type {Error} */ (e).message }); } }
    return ev;
  }
  /** Saves a JPEG of the tab. Never throws: a failed screenshot is logged, not fatal. @param {any} wc @param {number} step */
  async screenshot(wc, step) {
    if (!this.screenshots || !wc || wc.isDestroyed?.()) return '';
    try {
      const img = await Promise.race([wc.capturePage(), new Promise((_, rej) => setTimeout(() => rej(new Error('capture timeout')), 3000))]);
      if (!img || img.isEmpty()) return '';
      const name = `step-${String(step).padStart(3, '0')}.jpg`;
      const small = img.getSize().width > 1000 ? img.resize({ width: 1000 }) : img;
      fs.writeFileSync(path.join(this.dir, name), small.toJPEG(60));
      return name;
    } catch (e) { this.logger?.debug('screenshot failed', { error: /** @type {Error} */ (e).message }); return ''; }
  }
  /** @param {Record<string, any>} summary */
  close(summary) {
    const s = { taskId: this.taskId, ms: Date.now() - this.t0, ...this.redactor.value(summary) };
    this.scrub();
    if (this.dir) { try { fs.writeFileSync(path.join(this.dir, 'summary.json'), JSON.stringify(s, null, 2)); } catch (e) { this.logger?.warn('trace summary failed', { error: /** @type {Error} */ (e).message }); } }
    return s;
  }
}

/** Secrets can be learned mid-task (a password field is only known to be one after typing into it), so the finished
 *  trace is re-redacted with everything the task registered. */
Tracer.prototype.scrub = function () {
  if (!this.dir || !this.redactor.secrets.size) return;
  const f = path.join(this.dir, 'trace.jsonl');
  try { fs.writeFileSync(f, fs.readFileSync(f, 'utf8').split('\n').map(l => (l ? this.redactor.text(l) : l)).join('\n')); }
  catch (e) { this.logger?.warn('trace scrub failed', { error: /** @type {Error} */ (e).message }); }
  this.events = this.events.map(e => this.redactor.value(e));
};

/** Keeps the newest `keep` trace folders. @param {string} root @param {number} keep */
function prune(root, keep) {
  let dirs; try { dirs = fs.readdirSync(root).filter(d => fs.statSync(path.join(root, d)).isDirectory()).sort(); } catch { return; }
  for (const d of dirs.slice(0, Math.max(0, dirs.length - keep))) fs.rmSync(path.join(root, d), { recursive: true, force: true });
}

/** Reads a trace folder back. @param {string} dir */
function readTrace(dir) {
  const events = fs.readFileSync(path.join(dir, 'trace.jsonl'), 'utf8').split('\n').filter(Boolean).map(l => JSON.parse(l));
  let summary = null; try { summary = JSON.parse(fs.readFileSync(path.join(dir, 'summary.json'), 'utf8')); } catch { /* task still running or crashed */ }
  return { events, summary };
}

module.exports = { Logger, Tracer, readTrace };
