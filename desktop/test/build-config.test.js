// @ts-check
// Release config: the installer names the README and website link to must match what electron-builder produces.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const pkg = require('../package.json');

test('Windows, macOS and Linux targets are all configured', () => {
  const b = pkg.build;
  assert.deepEqual(b.win.target, ['nsis']);
  const mac = b.mac.target.map(t => t.target).sort();
  assert.deepEqual(mac, ['dmg', 'zip']);
  for (const t of b.mac.target) assert.deepEqual([...t.arch].sort(), ['arm64', 'x64']);
  assert.ok(b.linux.target.includes('AppImage') && b.linux.target.includes('deb'));
});

test('download links point at files the build actually makes', () => {
  const site = fs.readFileSync(path.join(__dirname, '../../website/download.html'), 'utf8');
  const links = [...site.matchAll(/releases\/latest\/download\/([\w.-]+)/g)].map(m => m[1]);
  const made = new Set([
    'Cairn-Setup-x64.exe', 'Cairn-mac-arm64.dmg', 'Cairn-mac-x64.dmg', 'Cairn-mac-arm64.zip', 'Cairn-mac-x64.zip',
    'Cairn-linux-x64.AppImage', 'Cairn-linux-x64.deb', 'Cairn-Android.apk', 'Cairn-Chat-Android.apk',
  ]);
  assert.ok(links.length > 0);
  for (const l of links) assert.ok(made.has(l), `website links to ${l}, which no build produces`);
});

test('desktop version matches the Android browser version', () => {
  const gradle = fs.readFileSync(path.join(__dirname, '../../android/app/build.gradle.kts'), 'utf8');
  assert.equal(gradle.match(/versionName = "([^"]+)"/)[1], pkg.version);
});
