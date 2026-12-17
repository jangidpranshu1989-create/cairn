// @ts-check
// Global per-task budget: steps, active time and model tokens. Time spent waiting for the user doesn't count.
'use strict';

/** Rough token estimate when a provider doesn't report usage (~4 chars per token). @param {any} messages */
function estimateTokens(messages) {
  let chars = 0;
  for (const m of messages || []) {
    chars += String(m.content || '').length;
    if (m.tool_calls) chars += JSON.stringify(m.tool_calls).length;
  }
  return Math.ceil(chars / 4);
}

class Budget {
  /** @param {{ maxSteps?: number, maxMs?: number, maxTokens?: number, now?: () => number }} [o] */
  constructor({ maxSteps = 40, maxMs = 6 * 60_000, maxTokens = 400_000, now = Date.now } = {}) {
    this.maxSteps = maxSteps; this.maxMs = maxMs; this.maxTokens = maxTokens; this.now = now;
    this.started = now(); this.waited = 0; this.steps = 0; this.tokens = 0; this.llmCalls = 0;
  }
  /** Active milliseconds used (excludes user waits). */
  elapsed() { return this.now() - this.started - this.waited; }
  remainingMs() { return Math.max(0, this.maxMs - this.elapsed()); }
  /** @param {number} ms */
  addWait(ms) { this.waited += Math.max(0, ms); }
  step() { this.steps++; }
  /** @param {{ total_tokens?: number, prompt_tokens?: number, completion_tokens?: number } | undefined} usage @param {any[]} [messages] @param {any} [reply] */
  addUsage(usage, messages, reply) {
    this.llmCalls++;
    const n = usage?.total_tokens || ((usage?.prompt_tokens || 0) + (usage?.completion_tokens || 0)) ||
      estimateTokens(messages) + estimateTokens(reply ? [reply] : []);
    this.tokens += n;
    return n;
  }
  /** Which limit is exhausted, or '' if none. */
  exceeded() {
    if (this.steps >= this.maxSteps) return 'steps';
    if (this.elapsed() >= this.maxMs) return 'time';
    if (this.tokens >= this.maxTokens) return 'tokens';
    return '';
  }
  /** 0..1, the largest fraction of any limit used. */
  used() { return Math.max(this.steps / this.maxSteps, this.elapsed() / this.maxMs, this.tokens / this.maxTokens); }
  snapshot() { return { steps: this.steps, ms: Math.round(this.elapsed()), tokens: this.tokens, llmCalls: this.llmCalls, waitedMs: Math.round(this.waited) }; }
}

module.exports = { Budget, estimateTokens };
