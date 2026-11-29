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

test('a wrong EMI in the text is corrected from the calculator formula', async () => {
  const { fixCalcText } = await import('../src/chatbot/uifix.js');
  const a = 'EMI roughly ₹1.75 lakh ke aas-paas aayegi, 20 lakh ke loan pe.\n\n```ui\n{"type":"calculator","inputs":[{"id":"p","value":2000000,"prefix":"₹"},{"id":"r","value":8.5},{"id":"n","value":20}],"outputs":[{"label":"EMI","expr":"p*(r/1200)*(1+r/1200)^(n*12)/((1+r/1200)^(n*12)-1)","prefix":"₹","big":true}]}\n```';
  const out = fixCalcText(a);
  assert.match(out, /₹17,356/); assert.ok(!out.split('```')[0].includes('1.75'));
  assert.equal(fixCalcText('EMI is ₹17,356.\n\n```ui\n' + a.split('```ui\n')[1]), 'EMI is ₹17,356.\n\n```ui\n' + a.split('```ui\n')[1]);
});

test('totals the calculator does not show are left alone', async () => {
  const { fixCalcText } = await import('../src/chatbot/uifix.js');
  const ui = '\n\n```ui\n{"type":"calculator","inputs":[{"id":"p","value":1000000},{"id":"r","value":9},{"id":"n","value":5}],"outputs":[{"label":"Monthly EMI","expr":"p*(r/1200)*(1+r/1200)^(n*12)/((1+r/1200)^(n*12)-1)","prefix":"₹","big":true}]}\n```';
  const out = fixCalcText('EMI lagbhag ₹25,000 hogi. Total tum ₹12,45,480 chukaoge, jisme ₹2,45,480 byaaj hai.' + ui);
  assert.match(out, /^EMI lagbhag ₹20,758 hogi\. Total tum ₹12,45,480 chukaoge, jisme ₹2,45,480 byaaj hai\./);
});
