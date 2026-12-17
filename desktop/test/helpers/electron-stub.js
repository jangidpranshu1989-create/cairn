// @ts-check
// Lets agent modules that import Electron (via store/llm) load under plain `node --test`. Only the pieces those modules
// touch at load time are provided: userData in a temp dir and a "no encryption" safeStorage. Nothing here stands in
// for browser behaviour — tests that need real pages run in Electron (test/integration.js, bench/).
'use strict';
const Module = require('node:module');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const userData = fs.mkdtempSync(path.join(os.tmpdir(), 'cairn-test-ud-'));
const electron = {
  app: { isPackaged: false, getPath: () => userData, getVersion: () => '0.0.0-test', on() {}, whenReady: () => Promise.resolve() },
  safeStorage: { isEncryptionAvailable: () => false, encryptString: (/** @type {string} */ s) => Buffer.from(s), decryptString: (/** @type {Buffer} */ b) => b.toString() },
  net: { fetch: (/** @type {any} */ url, /** @type {any} */ init) => fetch(url, init) }, nativeTheme: { shouldUseDarkColors: false },
  BrowserWindow: { getAllWindows: () => [] }, shell: {}, WebContentsView: class {}, Menu: {}, clipboard: {},
};
const M = /** @type {any} */ (Module);
const resolve = M._resolveFilename;
M._resolveFilename = function (/** @type {string} */ request, /** @type {any[]} */ ...rest) { return request === 'electron' ? 'electron-stub' : resolve.call(this, request, ...rest); };
require.cache['electron-stub'] = /** @type {any} */ ({ id: 'electron-stub', filename: 'electron-stub', loaded: true, exports: electron });
const store = require('../../src/main/store');
store.init?.();
module.exports = { userData, store };
