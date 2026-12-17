# Cairn agent reliability audit

Scope: the desktop browser agent (`desktop/src/main/agent/*`, `desktop/src/main/llm.js`, the agent wiring in
`desktop/src/main/main.js` and `tabs.js`). The Android agent (`android/app/src/main/java/app/cairn/browser/agent/*`)
mirrors the same design (`Progress.kt` mirrors `progress.js`) and shares most findings, but it can't be run end to end
in this environment (no Android SDK or emulator), so it is listed under "not covered" at the end.

Audit date: 2026-12-17, base commit `e1bbf4c`.

## How the agent loop works today

```
Agent.run(userText)
 ├─ chat.isTask(text)? ── no ──► talk(): streamed chat, may call web_search/read_article, may hand off via start_task
 └─ yes ──► loop(ctx), for step < agentMaxSteps (40):
       observe : nothing automatic. The model has to call read_page itself (snapshot = 220 elements + 3,500 chars).
       plan    : llm.chat({ messages: trimHistory(...), tools: DEFS })   (Cairn Cloud → keyless gateways)
       act     : execute(name, args) for each tool call, 75 s timeout per tool (none for ask_user/request_approval)
       verify  : none. The tool result is "Clicked [12] …" whether or not anything changed.
       guard   : Progress.verdict() → nudge / firm / wrap-up, based on "no new URL / first-time call" counters
```

## Reproduced before fixing

Each of these was run in real Electron 45 (headless, `xvfb-run`) with a throwaway probe script:

| # | Probe | Result |
|---|---|---|
| R1 | Page shows `alert()`, then the agent runs any injected script (snapshot, click, pageState) | **Hangs forever.** `executeJavaScriptInIsolatedWorld` never resolves while the dialog is open (probe gave up after 5 s). In the agent this becomes a 75 s tool timeout, then the next call hangs again. |
| R2 | Page busy in a long JavaScript loop, agent runs a snapshot | **Hangs forever** (same as R1). |
| R3 | `open_url` to a host that doesn't resolve | `loadURL` rejects with `ERR_NAME_NOT_RESOLVED`, the error is swallowed (`.catch(() => {})`) and the agent is told `Opened https://no-such-host.invalid/`. |
| R4 | Keyless fallback "Pollinations" with `tools` in the request | HTTP 400 `Invalid model or alias`. The third fallback can never serve an agent step. |

## Findings, ranked by severity

Severity: **S1** = hang, infinite loop or unsafe action. **S2** = silent wrong result or task failure.
**S3** = flakiness, slowness or poor diagnosability.

### S1: hangs, unbounded waits and unsafe actions

1. **JavaScript dialogs freeze every page script (R1).** `alert` / `confirm` / `prompt` / `beforeunload` are never
   handled. Every `dom.*` call after that blocks; with 75 s per tool and up to 40 steps the task can sit for the full
   6-minute budget without doing anything. (`dom.js run()`, `tools.js`)
2. **No timeout on injected scripts (R2).** `dom.run()` awaits `executeJavaScriptInIsolatedWorld` with no deadline. A
   busy or crashed renderer blocks the agent. (`dom.js:6`)
3. **The LLM call has no overall deadline.** One `llm.chat()` can take: 2 × 120 s (Cairn Cloud) + 1.5 s, then up to
   5 models × 90 s (keyless), then ~39 s of wake-up retries, then another 120 s × 6 retries ≈ **20+ minutes** for a
   single step. The 6-minute task budget is only checked between steps, so it doesn't stop this. (`llm.js chat()`)
4. **Waiting for the user has no limit.** `ask_user` and `request_approval` wait forever if the user walks away; the
   task never ends and the agent stays "busy" (a new request throws `Agent is busy`). (`main.js makeAgent`)
5. **Destructive actions aren't guarded.** Only payment/order buttons are blocked until approval (`FINAL_ACTION`).
   "Delete", "Send", "Unsubscribe", "Deactivate account", "Transfer" are clicked without asking. (`tools.js guardFinal`)
6. **`confirm()` dialogs** (often "Are you sure you want to delete?") would, once dialogs are handled, need a policy;
   accepting blindly would make deletes irreversible without the user.
7. **Malformed tool arguments are executed as `{}`.** `JSON.parse` failure is swallowed and the tool runs with no
   arguments (`open_url` → `https://undefined`, `click` → `Element undefined not found`). The model never learns its
   output was malformed, so it tends to repeat it. (`agent.js:161`, `agent.js:233`)
8. **No argument validation.** Missing `required` fields, wrong types (`id: "12"`), unknown enum values and unknown
   tool names reach the implementation and produce misleading errors.

### S2: silent failures and wrong results

9. **No verification after actions.** `click` reports success even when the page didn't change (covered by a cookie
   banner, element moved, handler not attached yet). The model has to notice on its own, which it often doesn't.
10. **Navigation errors swallowed (R3).** `open_url` always says "Opened …". `go_back` silently does nothing when there
    is no history.
11. **Clicks land on overlays.** The click uses page coordinates of the element centre. If a modal, cookie banner or
    sticky header covers that point, the overlay gets the click. There is no hit test (`elementFromPoint`).
12. **Elements inside iframes and shadow DOM are invisible to the agent.** `snapshotFn` uses `document.querySelectorAll`
    only, so login forms in iframes, payment iframes, and web-component UIs (shadow roots) can't be read or clicked.
13. **New tabs opened by the page are lost.** `target=_blank` / `window.open` from the agent tab create a normal tab
    (`tabs.js setWindowOpenHandler`); the agent keeps reading the old tab and has no tool to list or switch tabs.
14. **Typing isn't verified.** `type` uses `insertText`; when focus didn't land (overlay, iframe, element re-rendered)
    nothing is typed but the tool says `Typed into [id]`. Controlled inputs (React) are not re-checked.
15. **`click_text` matches big containers.** Candidates include every `div`/`span`; sorting by text length helps, but a
    short wrapper `div` with the same text as the button can win, and hidden-but-sized elements are not excluded.
16. **Stale element ids.** Ids are `data-cairn-id` attributes; on SPAs that re-render, ids vanish and the tool says
    "not found — call read_page again" (fine), but nothing re-snapshots automatically, costing a step each time.
17. **`select_option` isn't verified** and only handles native `<select>`.
18. **Tool output for errors isn't consistent.** Some failures start with `ERROR:`, others are plain sentences
    (`Element 5 not found.`, `No visible element …`). `Progress.record()` treats only `ERROR|SKIPPED|NOT DONE` as
    failure, so those count as progress and delay stuck detection.
19. **Keyless fallback Pollinations rejects tool calls (R4)**, so the fallback chain is shorter than it looks.

### S3: flakiness, slowness, diagnosability

20. **Hard-coded sleeps everywhere** instead of conditions: `settle()` (350 ms + poll `isLoading` + 400 ms),
    `mouseClick` (420 ms), `scroll` (500 ms), `wait` (1–8 s fixed), `background.withPage` (1.8 s + 2 × 600 ms). They
    are too long on fast pages and too short on slow ones (SPA content that loads after `did-stop-loading`).
21. **No network-idle or DOM-stability wait.** `isLoading()` is false long before XHR-driven content appears.
22. **Stuck detection is action-based only.** It counts repeated calls and new URLs, but not repeated *page states*:
    an SPA that never changes its URL, or an A→B→A→B loop of different calls on an unchanged page, isn't recognised as
    stuck until the generic idle counter fires.
23. **No automatic recovery.** On "nudge" the loop only adds a message; it never scrolls, reloads or goes back itself.
24. **Token budget is missing.** Steps and time are bounded, tokens are not. History trimming keeps the last 30
    messages, each up to 14,000 chars, so a single request can reach ~400 kB, which the server rejects (413).
25. **Temperature not set for agent steps.** `loop()` doesn't pass `temperature`; it depends on each provider's default
    (Cloud path) or 0.2 (keyless). Agent steps should be as deterministic as possible.
26. **No structured logs or traces.** Failures only show as UI step text. There is no per-task log, no screenshots, and
    no way to replay a failing task.
27. **CAPTCHA/OTP handling relies on the model.** `read_page` adds a NOTE, and the loop intervenes only if the model
    tries to collect a secret in chat. If the model keeps clicking around a CAPTCHA, it burns steps until wrap-up.
28. **Cookie banners are not dismissed**, so they cover buttons (see 11) and pollute the snapshot text.
29. **Errors swallowed in helper code:** `overlay` (`.catch(() => {})`, fine, cosmetic), `pageContext` (fine),
    `llm.js serverFetch` refresh (`catch {}`), `withPage` scroll (`catch(() => {})`). The agent-path ones (7, 10) are
    the harmful ones.
30. **Lint and type-check don't exist** for the desktop app; only 11 unit tests (progress, shopping, build config).

## Not covered by this audit

- Android agent (`Agent.kt`, `Progress.kt`, `PageTools.kt`): same design, likely the same classes of issues (1–3, 7–9,
  22–23). Can't be built or run here.
- Cairn Cloud server (`server/`): only touched as the LLM provider.
- Price comparison internals (`shopping.js`) beyond its use as a tool.

## Plan

Fix in this order (S1 first), each as a small commit with tests, then build the benchmark and iterate:
dialogs + script timeouts → LLM deadline + budgets → argument validation → navigation errors → readiness waits →
targeting (frames, shadow DOM, overlays, new tabs) → verification and fallback strategies → stuck detection and
recovery → safety guard for destructive actions → CAPTCHA/login pause → tracing and redaction.
