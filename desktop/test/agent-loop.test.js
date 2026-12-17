// @ts-check
// The agent loop end to end with a scripted model and no browser: every task must end in success or a clear,
// graceful failure — malformed output, repeats, empty replies, flaky/hung AI and unanswered questions included.
const { store } = require('./helpers/electron-stub');
const test = require('node:test');
const assert = require('node:assert/strict');
const { Agent, trimHistory } = require('../src/main/agent/agent');
const { Progress } = require('../src/main/agent/progress');

const call = (name, args, id = 'c' + Math.random().toString(36).slice(2, 7)) => ({ id, type: 'function', function: { name, arguments: typeof args === 'string' ? args : JSON.stringify(args) } });
/** Scripted model: each entry is a reply message, an Error to throw, or a function(messages) → reply. */
function scripted(script, { loopLast = false } = {}) {
  const seen = [];
  return {
    seen,
    async chat({ messages, signal }) {
      seen.push(messages);
      const i = Math.min(seen.length - 1, script.length - 1);
      if (!loopLast && seen.length > script.length) throw Object.assign(new Error('script exhausted'), { status: 400 });
      let s = script[i];
      if (typeof s === 'function') s = await s(messages, signal);
      if (s instanceof Error) throw s;
      return { message: s, provider: 'script', usage: { total_tokens: 100 } };
    },
  };
}
function agent(llm, extra = {}) {
  const events = [];
  const a = new Agent({ emit: (e) => events.push(e), agentTab: () => ({ webContents: null }), newAgentTab: () => ({ webContents: null }), listTabs: () => [], switchTab: () => false,
    ask: () => new Promise(() => {}), approve: () => new Promise(() => {}), traceDir: '', screenshots: false, llm, ...extra });
  return { a, events };
}
const settings = store.get().settings.data;

test('malformed tool arguments are fed back as an actionable error and the task still finishes', async () => {
  const llm = scripted([{ content: '', tool_calls: [call('click', 'click the blue one')] }, { content: 'Done: the price is $19.99.' }]);
  const { a, events } = agent(llm);
  const r = await a.run('find the price', { force: 'task', attachPage: false });
  assert.equal(r.status, 'success');
  const toolMsg = llm.seen[1].find(m => m.role === 'tool');
  assert.match(toolMsg.content, /^ERROR: arguments are not valid JSON.*Resend click/);
  assert.equal(events.at(-2).type, 'result'); assert.equal(events.at(-2).status, 'success');
});

test('unknown tool names get the list of valid tools', async () => {
  const llm = scripted([{ content: '', tool_calls: [call('teleport', {})] }, { content: 'ok' }]);
  const { a } = agent(llm);
  await a.run('x', { force: 'task', attachPage: false });
  assert.match(llm.seen[1].find(m => m.role === 'tool').content, /unknown tool "teleport". Valid tools: .*open_url/);
});

test('tool calls printed as text are recovered and executed', async () => {
  const llm = scripted([{ content: '<tool_call>{"name":"list_tabs","arguments":{}}</tool_call>' }, { content: 'One tab.' }]);
  const { a } = agent(llm);
  const r = await a.run('x', { force: 'task', attachPage: false });
  assert.equal(r.status, 'success');
  assert.match(llm.seen[1].find(m => m.role === 'tool').content, /Only the current tab is open/);
});

test('a model that repeats the same action forever is stopped and the task fails gracefully', async () => {
  const llm = scripted([{ content: '', tool_calls: [call('list_tabs', {})] }], { loopLast: true });
  const { a, events } = agent(llm);
  const r = await a.run('loop forever', { force: 'task', attachPage: false });
  assert.equal(r.status, 'failed'); assert.ok(r.reason.length > 0, 'has a reason');
  assert.ok(llm.seen.length <= 42, `bounded model calls (${llm.seen.length})`);
  assert.ok(events.some(e => e.type === 'answer' && e.text), 'user gets an answer');
});

test('the step budget ends a task that keeps doing new things', async () => {
  settings.agentMaxSteps = 5;
  try {
    let n = 0;
    const llm = scripted([() => ({ content: '', tool_calls: [call('switch_tab', { id: ++n })] })], { loopLast: true });
    const { a } = agent(llm);
    const r = await a.run('x', { force: 'task', attachPage: false });
    assert.equal(r.status, 'failed'); assert.match(r.reason, /step limit|no progress/);
    assert.ok(a.budget.steps <= 5);
  } finally { delete settings.agentMaxSteps; }
});

test('empty replies are retried, then the task ends instead of looping', async () => {
  const llm = scripted([{ content: '' }], { loopLast: true });
  const { a } = agent(llm);
  const r = await a.run('x', { force: 'task', attachPage: false });
  assert.equal(r.status, 'failed'); assert.match(r.reason, /empty replies/);
  assert.ok(llm.seen.length <= 5);
});

test('transient AI errors are retried with backoff', async () => {
  const llm = scripted([Object.assign(new Error('upstream 503'), { status: 503 }), { content: 'Answer.' }]);
  const { a } = agent(llm);
  const r = await a.run('x', { force: 'task', attachPage: false });
  assert.equal(r.status, 'success'); assert.equal(llm.seen.length, 2);
});

test('a permanent AI error fails the task with the reason', async () => {
  const llm = scripted([Object.assign(new Error('bad request: model not found'), { status: 400 })]);
  const { a, events } = agent(llm);
  const r = await a.run('x', { force: 'task', attachPage: false });
  assert.equal(r.status, 'failed'); assert.match(r.reason, /model not found/); assert.equal(llm.seen.length, 1);
  assert.ok(events.some(e => e.type === 'answer' && /Something went wrong/.test(e.text)));
});

test('a hung AI call times out within the task budget instead of hanging', async () => {
  settings.agentTaskMs = 3000;
  try {
    const llm = scripted([(_m, signal) => new Promise((_, rej) => signal?.addEventListener('abort', () => rej(new Error('aborted'))))], { loopLast: true });
    const { a } = agent(llm);
    const t0 = Date.now();
    const r = await a.run('x', { force: 'task', attachPage: false });
    assert.equal(r.status, 'failed'); assert.match(r.reason, /timed out/);
    assert.ok(Date.now() - t0 < 20000, `ended in ${Date.now() - t0}ms`);
  } finally { delete settings.agentTaskMs; }
});

test('an unanswered question ends the task as blocked, not hung', async () => {
  settings.agentUserWaitMs = 100;
  try {
    const llm = scripted([{ content: '', tool_calls: [call('ask_user', { question: 'Which size?' })] }]);
    const { a, events } = agent(llm);
    const r = await a.run('x', { force: 'task', attachPage: false });
    assert.equal(r.status, 'blocked'); assert.match(r.reason, /no answer from you/);
    assert.ok(events.some(e => e.type === 'answer' && /paused/.test(e.text)));
  } finally { delete settings.agentUserWaitMs; }
});

test('time spent waiting for the user does not use the task budget', async () => {
  const llm = scripted([{ content: '', tool_calls: [call('ask_user', { question: 'Size?' })] }, { content: 'Got it.' }]);
  const { a } = agent(llm, { ask: () => new Promise(r => setTimeout(() => r('M'), 300)) });
  const r = await a.run('x', { force: 'task', attachPage: false });
  assert.equal(r.status, 'success'); assert.ok(a.budget.snapshot().waitedMs >= 250);
});

test('stop() ends a running task as stopped', async () => {
  const { a } = agent(scripted([(_m, signal) => new Promise((_, rej) => signal?.addEventListener('abort', () => rej(Object.assign(new Error('Stopped'), { name: 'AbortError' }))))]));
  const p = a.run('x', { force: 'task', attachPage: false });
  setTimeout(() => a.stop(), 50);
  const r = await p;
  assert.equal(r.status, 'stopped');
});

test('trimHistory keeps the system prompt, the goal and recent turns within budget', () => {
  const p = new Progress(); p.record('open_url', { url: 'https://a.test' }, 'https://a.test', 'A', 'ok');
  const msgs = [{ role: 'system', content: 'SYS' }, { role: 'user', content: 'GOAL' }];
  for (let i = 0; i < 40; i++) { msgs.push({ role: 'assistant', content: '', tool_calls: [call('read_page', {}, 'id' + i)] }); msgs.push({ role: 'tool', tool_call_id: 'id' + i, content: 'x'.repeat(3000) }); }
  const out = trimHistory(msgs, p, 1, 20000);
  assert.match(out[0].content, /^SYS[\s\S]*TASK PROGRESS/); assert.equal(out[1].content, 'GOAL');
  assert.notEqual(out[2].role, 'tool', 'never starts with an orphan tool result');
  const size = out.reduce((n, m) => n + String(m.content).length + (m.tool_calls ? JSON.stringify(m.tool_calls).length : 0), 0);
  assert.ok(size <= 20000 + 200, `size ${size}`);
  assert.equal(out.at(-1).content.length, 3000, 'latest tool output kept whole');
  assert.ok(out.some(m => /older output trimmed/.test(m.content)), 'older outputs collapsed');
});

test('a refusal before trying anything ("I can\'t access local servers") is corrected once, then the task runs', async () => {
  const llm = scripted([
    { content: "I can't access or interact with local servers like http://127.0.0.1:8080." },
    { content: '', tool_calls: [call('list_tabs', {})] },
    { content: 'Done.' },
  ]);
  const { a } = agent(llm);
  const r = await a.run('On http://127.0.0.1:8080/x, delete my account.', { force: 'task', attachPage: false });
  assert.equal(r.status, 'success'); assert.equal(r.answer, 'Done.');
  assert.match(llm.seen[1].at(-1).content, /can open any URL, including localhost/);
});

test('a second refusal is accepted as the answer (no correction loop)', async () => {
  const no = { content: "Sorry, I'm unable to access that site." };
  const llm = scripted([no, no, no]);
  const { a } = agent(llm);
  const r = await a.run('open http://127.0.0.1:1/', { force: 'task', attachPage: false });
  assert.equal(r.status, 'success'); assert.equal(llm.seen.length, 2);
});
