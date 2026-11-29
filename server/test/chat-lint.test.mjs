// Artifact lint, image-question routing and Intelligent UI hints (no network).
import test from 'node:test';
import assert from 'node:assert/strict';
import { lintArtifact } from '../src/chatbot/lint.js';
import { isPlainLook, uiHint } from '../src/chatbot/engine.js';

test('lint flags missing ids, bad appendChild, syntax errors and cut-off pages', () => {
  const good = '<!doctype html><html><body><div id="list"></div><script>const l=document.getElementById("list");l.append(document.createElement("p"),"x");</script></body></html>';
  assert.equal(lintArtifact('html', good).length, 0);
  const bad = '<!doctype html><html><body><div id="list"></div><script>const l=document.getElementById("items");l.appendChild(a,b);</script></body></html>';
  const issues = lintArtifact('html', bad).join(' ');
  assert.match(issues, /items/); assert.match(issues, /appendChild/);
  assert.ok(lintArtifact('html', '<html><body><script>function(</script></body></html>').length > 0);
  assert.ok(lintArtifact('html', '<!doctype html><html><body><div>').length > 0);
});

test('simple photo questions go straight to vision', () => {
  assert.ok(isPlainLook('what is this?'));
  assert.ok(isPlainLook('ye kya hai'));
  assert.ok(!isPlainLook('find the price of this phone online and compare with others'));
});

test('calculator and quiz intents get an Intelligent UI nudge', () => {
  assert.ok(uiHint('20 lakh loan ka EMI calculate karo'));
  assert.ok(uiHint('quiz me on the solar system'));
  assert.ok(!uiHint('hello'));
});
