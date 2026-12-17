// @ts-check
// Lets the agent see downloads its clicks start: will-download marks the tab that started it (count + file path),
// and `track` gives sessions without a UI (the benchmark) a default save location instead of a Save dialog.
'use strict';
const path = require('node:path');
const fs = require('node:fs');

/** @param {any} wc @param {any} item */
function mark(wc, item) {
  if (!wc || wc.isDestroyed?.()) return;
  wc.cairnDownloads = (wc.cairnDownloads || 0) + 1;
  const rec = { file: '', name: item.getFilename(), state: 'progressing', url: item.getURL() };
  wc.cairnLastDownload = rec;
  item.once('done', (/** @type {any} */ _e, /** @type {string} */ state) => { rec.state = state; rec.file = item.getSavePath(); });
}

/** For headless sessions: save every download into dir and mark the tab. @param {any} ses @param {string} dir */
function track(ses, dir) {
  fs.mkdirSync(dir, { recursive: true });
  ses.on('will-download', (/** @type {any} */ _e, /** @type {any} */ item, /** @type {any} */ wc) => {
    item.setSavePath(path.join(dir, item.getFilename().replace(/[\\/:*?"<>|]/g, '_')));
    mark(wc, item);
  });
}

module.exports = { mark, track };
