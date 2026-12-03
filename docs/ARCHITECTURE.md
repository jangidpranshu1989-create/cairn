# Cairn architecture

Cairn is one product made of four parts that share a single backend, Cairn Cloud.

| Part | Folder | Stack | Role |
|---|---|---|---|
| Desktop browser | `desktop/` | Electron 45, vanilla JS UI | Agentic browser for Windows, macOS and Linux |
| Android browser | `android/app/` | Kotlin, Jetpack Compose, AndroidX WebKit | Full mobile browser with the same agent, plus phone approvals |
| Cairn Chat (Android) | `android/chat/` | Kotlin, Jetpack Compose | Native AI chat app (`app.cairn.chat`) |
| Cairn Cloud | `server/` | Node 22, Express, SQLite / Turso, WebSocket | Accounts, passkeys, pairing, approvals, sync, AI relay, chat engine |
| Website | `website/` (generated from `tools/site_pages/`) | Static HTML | Marketing site, downloads, changelog |

```
 Desktop (Electron) ─┐                         ┌─ Cairn Chat (Android)
 Android browser ────┼── HTTPS + WSS ──► Cairn Cloud (server/) ◄── HTTPS + SSE ─┤
                     │                         └─ Web chat (/chat)
                     └── device pairing, approvals, transfers, sync
```

## Desktop (`desktop/src`)

- `main/main.js` — app lifecycle, windows, IPC handlers (`handle('channel', …)`), auto-update (electron-updater).
- `main/tabs.js` — tab/webContents management.
- `main/agent/` — the agent loop and its tools. `progress.js` keeps the loop from repeating itself (journal, skip rules, escalation to a wrap-up). `shopping.js` searches several stores in hidden tabs and filters/ranks listings. `dom.js` holds scripts injected into pages in an isolated world.
- `main/llm.js` — all model access goes through Cairn Cloud (account quota or an anonymous per-install token). If the server is unreachable it falls back to keyless OpenAI-compatible gateways. No API keys live on the device.
- `main/passwords.js`, `passkeys.js`, `autofill.js` — local vault encrypted with the OS keychain (`safeStorage`).
- `main/cloud.js`, `sync.js` — account session and end-to-end encrypted sync.
- `preload/` — the narrow bridge exposed to the UI.
- `ui/` — browser chrome, settings pages and the assistant panel.

## Android (`android/`)

- `app/` — the browser. WebView-based tabs, Shield (blocking), passwords, downloads, reader mode, the same agent as desktop (`Progress.kt` mirrors `progress.js`), QR pairing and biometric payment approvals over a foreground WebSocket service.
- `chat/` — Cairn Chat.
  - `data/Api.kt` — HTTP client for `/api/chatbot`.
  - `data/Chat.kt` — conversation state. A turn is streamed as Server-Sent Events; events are consumed in order through a channel. If the stream drops, the client re-attaches to `GET /threads/:id/live?from=N` where `N` is the number of events it has applied, so the answer resumes exactly where it stopped.
  - `ui/` — Compose UI: `ChatScreen.kt` (home, list, composer), `Messages.kt` (bubbles, sources, actions), `Thinking.kt` (live reasoning panel), `Markdown.kt` (streaming-safe Markdown), `IntelligentUi.kt` (calculator/chart/quiz widgets), `Voice.kt` (Cairn Live), `CairnWidget.kt` / `Replies.kt` (home-screen widgets).
  - Both apps verify each other's signing certificate before sharing a sign-in.

## Cairn Cloud (`server/src`)

- `index.js` — Express app, security headers, rate limits, route mounting.
- `auth.js`, `passkey.js`, `oidc.js` — email/password (bcrypt, JWT + rotating refresh, CAPTCHA, lockout), WebAuthn passkeys, and an OpenID Connect provider ("Continue with Cairn").
- `devices.js`, `approvals.js`, `transfers.js` — phone pairing, 3-minute payment approvals, file transfers (≤100 MB, 24 h).
- `sync.js` — encrypted sync blobs (v2 change feed).
- `ai.js` — AI relay with provider fallback (Groq → NVIDIA → Gemini → OpenRouter → keyless gateways), quotas, anonymous device tokens, speech-to-text.
- `chatbot/` — the chat engine:
  - `engine.js` — system prompt, tool loop (web search, news, weather, markets, images, files, artifacts, memory), streaming.
  - `turns.js` — in-memory live turns. Every event gets an absolute position; small text events are merged to save memory but `replay(turn, from)` pads the log so positions always match what clients counted. A turn-level heartbeat keeps proxies from closing slow streams.
  - `index.js` — REST + SSE routes (see [API.md](API.md)).
  - `store.js` — threads, messages, blobs, preferences and memory.
  - `eleven.js` — optional ElevenLabs natural voice (TTS/STT).

## Data and privacy

- Payments always stop for explicit approval; card numbers, CVVs, PINs and passwords are masked before any page snapshot reaches a model.
- Local SQLite by default; Turso or Supabase when configured. Retention jobs prune approvals (30 days) and messages/audit logs (12 months).

## CI and releases

`.github/workflows/build.yml` runs server tests and smoke tests, desktop unit tests and installers on Windows, macOS and Linux, and Android unit tests plus APKs. On a `v*` tag a final `release` job downloads every build and attaches them to the GitHub release in one step, after checking that each platform's files are present.

## Cairn Chat × Cairn browser bridge

When Cairn Chat sends `client.browser: true` (the Cairn browser with the same signing key is installed and exposes the `app.cairn.browser.web` provider), the server's `web_search` and `browse` tools first ask the phone. The answer stream carries a `{t:"client", id, tool, args, until}` event; Cairn Chat calls the browser's `WebBridgeProvider` (signature-checked) which runs Cairn Search or a background WebView, and posts the result to `POST /api/chatbot/client/:id`. If the phone doesn't answer in time (14 s search, 25 s browse) or fails twice, the server does the work itself. Only public http(s) sites are opened on the phone.

## Cairn Study (`android/study`)

A third Android app (package `app.cairn.study`) signed with the same release key as the browser and Cairn Chat.

- **Data**: Room (`data/Db.kt`) with notes, attachments, flashcards, exams, results, study days, reminders, penalties, teacher messages and focus logs. `notes_fts` and `results_fts` are FTS4 tables kept in sync by Room. Files live in `filesDir/att`.
- **Notes** render in a WebView (`assets/md/note.html`, served by `WebViewAssetLoader`) with Markdown, KaTeX, highlight.js, task toggles and `[[wiki]]` links calling back into Compose.
- **Weak topics**: chapter percentages come from `ExamDao.chapterScores()`; a note is weak when its chapter (or title/tags) matches a chapter below the threshold. `Repo.revisionPlan()` and the card queue put weak chapters first; SM-2 intervals are capped so cards come back before the next exam.
- **Guru** (`ai/Teacher.kt`) calls Groq chat completions with tools (report, notes, cards, exams, reminders, focus, navigation, penalties, `web_search`, `browse`). `web_search`/`browse` go through the Cairn browser's `content://app.cairn.browser.web` provider (signature-checked); without it Guru falls back to Groq's `compound-mini` web search. Voice uses the on-device `SpeechRecognizer` and `TextToSpeech`.
- **Background**: exact alarms (`service/Services.kt`), a `DailyWorker` for revision reminders, streak warnings and penalties, and Glance widgets (`widget/Widgets.kt`) for streak tick, exam countdown and quick notes.
- **Privacy**: the Groq key is sealed with an Android Keystore AES key; notes and exam scores can require biometrics; encrypted backups use PBKDF2 + AES-GCM.
