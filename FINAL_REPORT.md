# Cairn agent reliability: final report

Branch `reliability/agent-hardening`, base `e1bbf4c`. Scope: the desktop (Electron) agent. Audit: [AUDIT.md](AUDIT.md).
Iteration log: [PROGRESS.md](PROGRESS.md). Setup and commands: [desktop/README.md](desktop/README.md).

## Exit criteria status

| Criterion | Status | Evidence |
|---|---|---|
| Lint passes | **Met** | `npm run lint`: 0 problems |
| Type-check passes | **Met** | `npm run typecheck`: 0 errors (files marked `// @ts-check`) |
| Unit tests pass | **Met** | `npm test`: 69/69 |
| Browser integration (no AI) | **Met** | `npm run test:integration`: 19/19 in real Electron |
| E2E success ≥ 95% | **Not met (not measurable here)** | Every keyless AI provider is rate-limited from this sandbox (below). Last partial run: 5 of 9 tasks reached passed; of the 4 failures, 1 was a fixture bug (fixed, now passing in integration) and 3 were `AI error 429` with 0 steps. |
| 0 hangs across 3 full runs | **Not verified** | No full run was possible. In every partial run and in all integration and unit runs, 0 hangs; every task ended with a status and reason. |
| 3 consecutive runs identical or better | **Not verified** | Same reason. |
| Every task ends in success or graceful failure with reason | **Met in everything that ran** | Unit tests cover hung AI, malformed output, loops, budgets, unanswered questions; rate-limited tasks end `failed` with the provider's message. |

### Why the E2E benchmark couldn't run

The agent needs a tool-calling LLM. Without a key, Cairn uses free gateways. From this sandbox:

- Kilo: HTTP 429 `PROMOTION_MODEL_LIMIT_REACHED` ("come back later") on every free model, re-checked several times.
- OVH: HTTP 429 "API rate limit exceeded".
- Pollinations: about one reply per 45 s and rejects tool calls (audit R4).

I did not use Cairn Cloud for the benchmark: it runs on the owner's Groq/NVIDIA keys with a shared per-IP quota, and
~140 benchmark tasks × ~5 model calls could use up real users' AI quota. To finish the measurement, run:

```sh
cd desktop
CAIRN_AI_URL=https://api.openai.com/v1/chat/completions CAIRN_AI_MODEL=gpt-4o-mini CAIRN_AI_KEY=sk-... \
  npm run test:all
```

Any OpenAI-compatible endpoint with tool calls works. `npm run bench` exits non-zero unless ≥ 95% and 0 hangs.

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
9. **Smaller bugs found by the new checks:** ReferenceError in "Show in folder" (lint), rate-limit errors losing the
   provider message, a broken infinite-scroll fixture, trace timestamps overwritten by durations.

## Tests built

- 69 unit tests: utilities, argument validation, budgets, redaction, tracing, loop detection, safety rules, LLM error
  parsing, and the agent loop with a scripted model (malformed arguments, unknown tools, text-only tool calls, repeat
  loops, step budget, empty replies, 503 retry, 400 no-retry, hung AI, unanswered question, stop).
- 19 integration tests in real Electron against local fixtures, no AI: slow page, DNS error, 404, search submit,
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
| Unit | 69/69 |
| Integration (real browser, no AI) | 19/19 |
| E2E (AI) | Not measured: AI providers rate-limited. Partial: 5/9 reached, 0 hangs, failures explained above. |

## Known limitations

- The Android agent was not changed or tested (no Android SDK/emulator here); it likely shares audit findings 1-3, 7-9,
  22-23.
- Closed shadow roots and canvas-only UIs can't be read.
- Agent quality still depends on the model. A weak free model can choose wrong actions; the guards make it fail
  gracefully, not succeed.
- The type-check covers files marked `// @ts-check` (the agent, LLM and bench code), not the whole UI.
- Real-site tasks depend on those sites being up and unchanged.

## Remaining risks

- The ≥ 95% / 3-run criteria are unproven until the benchmark runs with a working model.
- Free gateways' limits can change at any time; production users should be on Cairn Cloud or their own key.
- Sites with anti-bot protection will hand off to the user often (by design).
