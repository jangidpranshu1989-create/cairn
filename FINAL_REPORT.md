# Cairn agent reliability: final report

Branch `reliability/agent-hardening`, base `e1bbf4c`. Scope: the desktop (Electron) agent. Audit: [AUDIT.md](AUDIT.md).
Iteration log: [PROGRESS.md](PROGRESS.md). Setup and commands: [desktop/README.md](desktop/README.md).

## Exit criteria status

| Criterion | Status | Evidence |
|---|---|---|
| E2E success ≥ 95% | **Met** | 46/46 (100%) in each of 3 consecutive full runs ([results](desktop/bench/results/2026-12-17-3-runs.md)) |
| 0 infinite loops / hangs across 3 full runs | **Met** | hangs 0, crashes 0 in all 3 runs; longest task 76 s, under the 6 min task budget |
| 3 consecutive runs identical or better | **Met for results, not for speed** | Same 46/46 pass set every run. Avg time per task rose 12.6 s → 16.7 s → 20.9 s; browser tool time stayed flat (~110 s per run) while average AI response time rose 2.8 s → 3.7 s → 4.7 s (Cloud model latency under load) |
| Every task ends in success or graceful failure with reason | **Met** | Every task in every run ended with a status; unit tests cover hung AI, malformed output, loops, budgets, unanswered questions, refusals |
| Lint passes | **Met** | `npm run lint`: 0 problems |
| Type-check passes | **Met** | `npm run typecheck`: 0 errors (files marked `// @ts-check`) |
| Unit tests pass | **Met** | `npm test`: 74/74 |
| Browser integration (no AI) | **Met** | `npm run test:integration`: 20/20 in real Electron |

### How the benchmark was run

The agent needs a tool-calling LLM. The keyless free gateways were rate-limited from the test machine (Kilo 429
`PROMOTION_MODEL_LIMIT_REACHED`, OVH 429), so with the owner's permission the benchmark used Cairn Cloud
(Groq/NVIDIA). Each benchmark task gets a fresh anonymous install (the anonymous limit is 150 calls/day/install; a
full run needs ~175 calls); the server's per-IP daily cap still applies. 3 runs = 520 AI calls. 7 of them were
answered by the free fallback while Cloud was busy, which is the app's normal fallback path.

To reproduce with your own key instead:

```sh
cd desktop
CAIRN_AI_URL=https://api.openai.com/v1/chat/completions CAIRN_AI_MODEL=gpt-4o-mini CAIRN_AI_KEY=sk-... \
  npm run test:all
```

Results depend on the model; the numbers above are for Cairn Cloud's models on 2026-12-17.

## Root causes found and fixed

Ranked by impact. Each was reproduced first (probe script, stack trace or failing test).

1. **Every browser tool crashed.** The agent read `tab.webContents`, which tab objects never had, so every page action
   threw. Fixed with a `webContents` getter in `tabs.js`. This alone explains "sometimes it does nothing".
2. **Hangs on JS dialogs and busy pages.** `alert()` or a long script froze every injected script forever. Now every
   page script has a deadline, dialogs are handled (destructive `confirm()` asks the user), and the page counts as
   ready on real signals (load, DOM stable, no relevant pending requests; long-polls ignored), not fixed sleeps.
3. **Unbounded waits.** One LLM step could take 20+ minutes of nested retries; waiting for the user had no limit.
   Now one deadline covers all retries of a step, the task has step/time/token budgets, retries back off and honor
   Retry-After, and user waits are bounded (time waiting for the user isn't charged to the task).
4. **Silent wrong results.** Navigation errors reported as "Opened", clicks on overlays, typing that didn't land,
   clicks that changed nothing all reported success. Now navigation reports DNS/HTTP errors, clicks hit-test first,
   typing is read back, and every action reports whether the page actually changed.
5. **Invisible elements.** Iframes (same and cross-origin), shadow DOM, new tabs/popups and cookie banners are now
   handled; stale element ids are re-found or reported, never mis-clicked.
6. **Loops.** Stuck detection now watches repeated actions and repeated page states (A→B→A→B on an unchanged page),
   tries recovery, then stops with a reason. Malformed or invalid tool arguments are rejected back to the model
   instead of executing as `{}`.
7. **Unsafe actions.** Delete/send/unsubscribe/transfer and payments need the user's approval; CAPTCHA, login and 2FA
   pause and ask the user.
8. **No diagnosability.** Structured JSON logs, per-task traces with screenshots, a replay command, and redaction of
   secrets (including secrets learned mid-task, a leak found by replaying a real trace).
9. **Found by the benchmark with a real model:**
   - Dev builds pointed Cairn Cloud at `localhost:8787` and silently fell back to a weaker free model; the reason
     for skipping Cloud is now logged.
   - "Continue to shipping" on a `/checkout…` URL was blocked as if it were a payment. Buttons that name a later,
     non-paying step are now exempt; anything mentioning pay, order or buy is still blocked.
   - The model refused localhost tasks ("I can't access local servers") without trying. That kind of refusal is
     now corrected once.
   - After the user solved a CAPTCHA, the stale page still showed it. The agent now reloads once (never when a
     password form is on the page).
   - Infinite feeds were stopped as "no progress", because scrolling a growing page counted as idling. Page
     growth now counts as progress.
   - Temporary page errors (503, "try again") were given up after one retry. They are now flagged so the model
     retries up to 3 times.
   - Identical "Add to cart" buttons couldn't be told apart, so the model clicked the wrong product. Repeated
     labels now show their item: `"Add to cart" (in: Laptop Stand)`.
10. **Smaller bugs found by the new checks:** ReferenceError in "Show in folder" (lint), rate-limit errors losing the
   provider message, a broken infinite-scroll fixture, trace timestamps overwritten by durations, a password visible
   in traces before the field was known to be secret.

## Tests built

- 74 unit tests: utilities, argument validation, budgets, redaction, tracing, loop detection, safety rules, LLM error
  parsing, and the agent loop with a scripted model (malformed arguments, unknown tools, text-only tool calls, repeat
  loops, step budget, empty replies, 503 retry, 400 no-retry, hung AI, unanswered question, stop).
- 20 integration tests in real Electron against local fixtures, no AI: identical buttons after a layout flip, slow page, DNS error, 404, search submit,
  masked password, new-tab follow, iframe form, cross-origin iframe, shadow DOM, alert, destructive denied, payment
  blocked, late element, infinite scroll, honest no-change, stale id, focus-only change, long-poll, downloads.
- E2E benchmark: 46 tasks (32 local fixtures incl. chaos variants, 14 real sites: the-internet.herokuapp.com,
  quotes.toscrape.com, books.toscrape.com, Wikipedia, httpbin forms, example.com), objective pass checks, one command
  for table + success rate + avg steps + avg time + hangs, multi-run consistency summary.

## Final metrics

| Suite | Result |
|---|---|
| Lint | 0 problems |
| Type-check | 0 errors |
| Unit | 74/74 |
| Integration (real browser, no AI) | 20/20 |
| E2E run 1 | 46/46 (100%), 0 hangs, avg 3.1 steps, 12.6 s |
| E2E run 2 | 46/46 (100%), 0 hangs, avg 3.3 steps, 16.7 s |
| E2E run 3 | 46/46 (100%), 0 hangs, avg 3.3 steps, 20.9 s |

## Known limitations

- The Android agent was not changed or tested (no Android SDK/emulator here); it likely shares audit findings 1-3, 7-9,
  22-23.
- Closed shadow roots and canvas-only UIs can't be read.
- Agent quality still depends on the model. A weak free model can choose wrong actions; the guards make it fail
  gracefully, not succeed.
- The type-check covers files marked `// @ts-check` (the agent, LLM and bench code), not the whole UI.
- Real-site tasks depend on those sites being up and unchanged.

## Remaining risks

- 46 tasks is a sample. 32 run on local fixtures built to reproduce real failure modes and 14 on stable public test
  sites. Big commercial sites (Amazon, Flipkart, airline sites) weren't benchmarked: they change often and block bots,
  so results there will be lower and less stable.
- Success depends on the AI model. With a weaker or slower model expect fewer passes. The guards make failures
  graceful, but they can't make a weak model succeed.
- AI latency is the main cause of slow tasks (it grew across the runs while browser time stayed flat).
- Free gateways' limits can change at any time; production users should be on Cairn Cloud or their own key.
- Sites with anti-bot protection will hand off to the user often (by design).
