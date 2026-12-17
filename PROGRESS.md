# Fix loop log

Each entry: what failed, why (reproduced, not guessed), what changed, and the result after the change.
Base commit `e1bbf4c`, branch `reliability/agent-hardening`.

## 0. Baseline audit

Reproduced in real Electron before changing anything (see [AUDIT.md](AUDIT.md)): `alert()` freezes every page script
forever (R1), a busy page does the same (R2), DNS failure reported as "Opened" (R3), the Pollinations fallback rejects
tool calls (R4). 30 findings ranked S1-S3. No benchmark existed, so there is no baseline success rate.

## 1. Every browser tool crashed: `tab.webContents` undefined

- Failed: the first benchmark run. Every task that touched a page failed on step 1.
- Why: the agent did `ctx.agentTab().webContents`, but tab objects in `tabs.js` keep the view as `tab.view` and never
  had a `webContents` field. Every browser tool threw `Cannot read properties of undefined (reading 'isDestroyed')`.
  Found from the stack trace in `agent.log`, reproduced with a one-task run.
- Changed: `tabs.js` defines a non-enumerable `webContents` getter on every tab (commit `2e82155`).
- Result: browser tools run; local tasks start passing.

## 2. Harness died on `pw:query` IPC

- Failed: tasks that opened login pages threw "No handler registered for 'pw:query'".
- Why: the password-manager preload asks the main process on every page with a password field; the harness didn't
  register the handlers that `main.js` normally registers.
- Changed: the harness registers inert `pw:query` / `pw:offer` handlers (no stored passwords).
- Result: login task passes.

## 3. Rate limits looked like crashes

- Failed: after 5 passing local tasks, the next tasks failed with "AI error 429" after 0 steps.
- Why: the keyless gateway (Kilo) returns 429 `PROMOTION_MODEL_LIMIT_REACHED`; our retries ignored the provider's
  wait and gave up, and the error text dropped the provider message.
- Changed: `llm.js` keeps the provider message and the Retry-After wait (header or "retry after Ns"); `util.retry`
  honors it with a cap; the agent retries model calls 6 times with backoff inside the task deadline (commit `88741fe`).
  Unit-tested in `llm.test.js` and `agent-loop.test.js` (503 retried, 400 not retried, hung AI times out).
- Result: tasks fail gracefully with "AI error 429: … come back later" instead of crashing. The limit itself is
  outside our control (entry 8 covers how the benchmark was finally run).

## 4. Lint found a real bug in downloads

- Failed: `eslint` reported `s is not defined` in `main.js` `downloads:openFolder` / `downloads:reveal`.
- Why: a leftover variable name; clicking "Show in folder" would throw a ReferenceError.
- Changed: fixed the handlers, removed the unused `agentTab` (commit `3609d86`).
- Result: lint clean, type-check clean.

## 5. Infinite-scroll task: `feedMax=0`

- Failed: `infinite-scroll` in the AI benchmark (18 steps, then the model gave up) and the matching integration test.
- Why: reproduced with the no-AI integration test: the fixture's feed cards were so short that 10 cards fit in the
  viewport, so the page never scrolled and the sentinel never triggered. The fixture was broken, not the agent.
- Changed: fixture cards get `min-height: 90px` (the test and the pass condition are unchanged).
- Result: integration 19/19.

## 6. Replay showed secrets and wrong timestamps in traces

- Failed: replaying the `login` trace showed the password `wonderland42` in the `tool_call` args and the model
  response, and every result line showed a duration instead of a timestamp.
- Why: (a) a field is only known to be a password field after typing into it, but the call was logged before that;
  (b) trace events used `ms` for the timestamp and tool events also had `ms` (duration), which overwrote it.
- Changed: `type` calls log `[N chars]` and the typed text only goes into the result if the field is not secret;
  the finished trace is re-scrubbed with every secret learned during the task, the logger learns them too; event
  timestamp renamed to `at`. Two new unit tests.
- Result: unit 69/69, integration 19/19, the replayed login trace no longer contains the password.

## 7. Multi-run benchmark would delete its own traces

- Why: the tracer keeps the newest 40 task folders; three runs of 46 tasks would delete run 1's traces.
- Changed: `CAIRN_TRACE_KEEP` (benchmark sets it very high; the app default stays 40).

## 8. Benchmark with a real model (Cairn Cloud, with the owner's permission)

| Failed | Why (from the replayed trace) | Changed |
|---|---|---|
| Tasks fell back to the free model and 4 failed with `NO_AI` | Dev builds use `serverUrl = http://localhost:8787`; the Cloud error was thrown away on fallback | Bench passes `CAIRN_SERVER`; the reason Cloud was skipped is logged |
| destructive-guard: answered "I can't access local servers", 0 steps | The model refused without trying | System prompt says it's a real browser; a capability refusal before any tool use is corrected once (2 unit tests) |
| layout-shift: "Continue to shipping" BLOCKED | `/checkout-lite` matched the payment URL rule, so any "Continue" counted as a pay click | Labels naming a later non-paying step are exempt; anything with pay/order/buy/confirm/currency stays blocked (unit test) |
| captcha-pause: blocked after the user said "done" | The page still showed the stale CAPTCHA | Reload once after "done" if the CAPTCHA is still shown and there's no password form |
| infinite-scroll: wrapped up at step 10, `feedMax=20` | Scroll + read on one URL never counted as progress, even though the page grew 442 → 2842 px | Page height growth counts as progress (unit test for growing vs flat page) |
| flaky-api: gave up after one retry on a 503 | The model treated the error as final | Page note for temporary errors and a retry rule in the prompt (unit test) |
| chaos-layout-change: added Desk Lamp instead of Laptop Stand | Six identical `button "Add to cart"` lines, so the model guessed | Repeated labels show their item `(in: Laptop Stand)` (integration test) |
| 7 real-site tasks failed in 0.3 s | Anonymous Cloud limit, 150 calls/day/install | Bench uses a fresh anonymous install per task (per-IP cap still applies) |
| real-httpbin-form: denied | "Submit order" correctly asked for approval; the simulated user denied by default | The task's user approves, and the check now also requires that approval was asked (stricter) |

## Success rate history (AI benchmark)

| When | Scope | Result | Note |
|---|---|---|---|
| Iteration 1 | local | 0 / first tasks | every browser tool crashed (entry 1) |
| Iteration 3 | local, 9 tasks reached before stopping | 5 pass, 4 fail | 1 fixture bug (entry 5), 3 were AI 429 with 0 steps |
| Cloud, first full run | all 46 | 37/46 = 80.4% | 6 lost to the anonymous quota, 3 real agent failures |
| After entry 8 fixes | the 10 failing tasks | 9/10, then 10/10 | |
| Final, 3 consecutive runs | all 46 | 46/46, 46/46, 46/46 = 100% | 0 hangs, 0 crashes |
