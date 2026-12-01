import { test } from 'node:test';
import assert from 'node:assert/strict';
import { extractLinks, extractSearchForm, pickLink } from '../src/chatbot/browse.js';
import { isHinglish, pieces, speechLang } from '../src/chatbot/speech.js';
import { evalExpr, fenceBareUi, normalizeUi } from '../src/chatbot/uifix.js';

test('bare widget JSON gets fenced so it renders instead of showing as text', () => {
  const ans = 'Chalo calculate karte hain:\n\n{"type":"calculator","title":"Height","inputs":[{"id":"d","label":"Distance","value":20}],"outputs":[{"label":"Height","expr":"d*tand(30)"}]}\n\nBas itna.';
  const out = fenceBareUi(ans);
  assert.match(out, /```ui\n\{"type":"calculator"/);
  assert.match(out, /\}\n```/);
  assert.ok(out.includes('Bas itna.'));
  assert.equal(fenceBareUi(out), out, 'already fenced stays the same');
  assert.ok(normalizeUi(ans).includes('```ui'));
  assert.equal(fenceBareUi('Use {"a":1} in JSON'), 'Use {"a":1} in JSON', 'ordinary JSON is left alone');
});

test('calculator understands trig in radians and degrees', () => {
  assert.ok(Math.abs(evalExpr('20*tand(30)', {}) - 11.547) < 0.001);
  assert.ok(Math.abs(evalExpr('sin(rad(90))', {}) - 1) < 1e-9);
  assert.ok(Math.abs(evalExpr('deg(atan(1))', {}) - 45) < 1e-9);
  assert.equal(evalExpr('hypot(3,4)', {}), 5);
});

test('browse: links, search form and click targets', () => {
  const html = '<a href="/pricing">Pricing</a><a href="#top">Top</a><a href="javascript:void(0)">x</a><a href="https://ex.com/docs" aria-label="Docs"></a><a href="/blog/post-1">Read the launch post</a>'
    + '<form action="/search" method="get"><input type="hidden" name="lang" value="en"><input type="search" name="q"></form>';
  const links = extractLinks(html, 'https://ex.com/');
  assert.deepEqual(links.map(l => l.url), ['https://ex.com/pricing', 'https://ex.com/docs', 'https://ex.com/blog/post-1']);
  assert.equal(pickLink(links, 'pricing').url, 'https://ex.com/pricing');
  assert.equal(pickLink(links, 'launch post').url, 'https://ex.com/blog/post-1');
  assert.equal(pickLink(links, '2').url, 'https://ex.com/docs');
  assert.equal(pickLink(links, 'nothing here'), null);
  const f = extractSearchForm(html, 'https://ex.com/');
  assert.deepEqual(f, { action: 'https://ex.com/search', name: 'q', hidden: [['lang', 'en']] });
});

test('speech: Hinglish detection, language and chunking', () => {
  assert.ok(isHinglish('Arre yaar, chal isko simple tareeke se samajhte hain'));
  assert.ok(!isHinglish('The height equals distance times tan theta'));
  assert.equal(speechLang('Kya haal hai bhai, sab theek hai na?').tl, 'hi');
  assert.equal(speechLang('Hello there, how are you?').tl, 'en-IN');
  assert.equal(speechLang('नमस्ते दोस्त').tl, 'hi');
  assert.equal(speechLang('Bonjour', 'fr-FR').tl, 'fr-FR');
  const long = 'This is a sentence. '.repeat(40);
  const ps = pieces(long);
  assert.ok(ps.length > 2 && ps.every(p => p.length <= 190));
  assert.equal(ps.join(' ').replace(/\s+/g, ' ').trim(), long.trim());
});
