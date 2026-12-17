# Cairn desktop: agent reliability, tests and benchmark

This folder is the Electron desktop browser. This README covers how to set it up, run the agent, and run the
reliability test suite and end-to-end benchmark. For the product itself see the [root README](../README.md).

## Setup

Requirements: Node 20+, npm. On headless Linux also `xvfb-run` (package `xvfb`).

```sh
cd desktop
npm ci
npm start            # run the browser
```

## AI provider

The agent needs an OpenAI-compatible chat model that supports tool calls.

| Variable | Meaning |
|---|---|
| (none) | Use Cairn Cloud (signed-in account or anonymous install), then keyless free gateways. Dev builds use `http://localhost:8787` unless `CAIRN_SERVER` is set; `npm run bench` sets it to the production Cloud. |
| `CAIRN_AI=cloud` | What the published results used: Cairn Cloud first. |
| `CAIRN_AI=free` | Skip Cairn Cloud, use the keyless free gateways only (rate-limited, shared). |
| `CAIRN_AI_URL` | Your own endpoint, e.g. `https://api.openai.com/v1/chat/completions`. Disables Cairn Cloud. |
| `CAIRN_AI_MODEL` | Model name, comma-separated fallbacks allowed (`gpt-4o-mini,gpt-4.1-mini`). |
| `CAIRN_AI_KEY` | Bearer key for `CAIRN_AI_URL`. Never written to logs or traces. |

## Checks

```sh
npm run lint              # eslint (main process, preload, bench, tests)
npm run typecheck         # tsc on every file marked // @ts-check
npm test                  # unit tests (node --test), no browser, no AI
npm run test:integration  # real Electron + local fixture sites, scripted tool calls, no AI
npm run check             # all four above
```

## End-to-end benchmark

The runner defaults to `CAIRN_AI=free` (keyless gateways, often rate-limited). Use `CAIRN_AI=cloud` for Cairn Cloud, or
`CAIRN_AI_URL` / `CAIRN_AI_MODEL` / `CAIRN_AI_KEY` for your own model.

```sh
npm run bench                       # all 46 tasks once (32 local fixtures + 14 real public sites)
npm run bench:local                 # local fixtures only
npm run bench -- --runs 3           # three full runs + consistency summary
npm run bench -- --only login,spa   # selected tasks
npm run test:all                    # check + 3 benchmark runs
```

The runner starts the fixture server (`bench/fixtures/server.js`), launches real Electron, gives each task to the
agent exactly as a user would type it, and checks the result objectively: server-side state recorded by the fixture
(form actually submitted, item actually deleted, file actually downloaded) or exact facts in the answer for real
sites. It prints a pass/fail table, success rate, average steps and time, and hangs, and exits non-zero unless the
success rate is at least 95% with no hangs. Results go to `bench/out/<timestamp>/` (or `--out dir`): `run-N.json`,
per-task traces and screenshots.

Chaos: tasks marked `chaos` make the fixture inject slow responses, 500 errors, flaky elements, late-loading content,
overlays and re-rendering DOM.

## Logs, traces and replay

Every task writes to `<userData>/agent/` (benchmark: the output folder):

- `agent.log`: JSON lines (task start/end, retries, errors with stacks).
- `traces/<task>/trace.jsonl`: every model request/response, tool call, tool result, dialog, approval and final
  status, plus `step-NNN.jpg` screenshots. Passwords, OTPs, API keys, card numbers and anything typed into a
  password field are replaced with `[secret]`, including mentions that happened before the field was known to be
  secret (the finished trace is re-scrubbed).

```sh
npm run replay -- bench/out/<run> --list          # one line per task: status, steps, time, reason
npm run replay -- bench/out/<run>/traces/run1-login   # step-by-step timeline
npm run replay -- <trace dir> --json              # machine-readable
```

## How the agent is kept reliable (short version)

- Every page script has a deadline; JS dialogs are handled (destructive `confirm()` asks the user).
- Readiness = load finished + DOM stable + no pending requests that matter (long-polls ignored), not fixed sleeps.
- Targeting covers same- and cross-origin iframes, open shadow roots, new tabs/popups, cookie banners and overlays
  (hit test before clicking), with re-find for stale element ids.
- Every action is verified: the tool reports whether the page actually changed, and failures are explicit.
- Budgets for steps, time, tokens; one deadline across all LLM retries; retries with backoff that honor Retry-After.
- Stuck detection on repeated actions and repeated page states, automatic recovery, then a graceful stop with reason.
- Destructive actions, sends and payments need the user's approval; CAPTCHA, login and 2FA pause and ask the user.

Latest results: [bench/results/2026-12-17-3-runs.md](bench/results/2026-12-17-3-runs.md).

Details: [AUDIT.md](../AUDIT.md), [PROGRESS.md](../PROGRESS.md), [FINAL_REPORT.md](../FINAL_REPORT.md).
