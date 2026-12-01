# Cairn Cloud API

Base URL: your `PUBLIC_URL` (the hosted instance is `https://cairn-cloud-zzhe.onrender.com`). All routes are under `/api` unless noted. Request and response bodies are JSON.

## Authentication

- **Accounts:** `POST /api/auth/login` returns an access token (JWT, short-lived) and a refresh token. Send `Authorization: Bearer <access>`; refresh with `POST /api/auth/refresh`.
- **Anonymous devices:** `POST /api/ai/device` with `{ "platform": "desktop" | "android" }` returns `{ token }`, a per-install token with a small fair-use quota. AI and chat routes accept it the same way.
- Errors look like `{ "error": "message", "code": "machine_code" }`. `429` means rate-limited or busy; `503` means a feature is not configured on the server.

## Health

| Method | Path | Notes |
|---|---|---|
| GET | `/api/health` | `{ ok, time, uptime, version, storage }` |
| GET | `/api/ai/status` | Whether any AI provider is ready |

## Accounts — `/api/auth`

`GET /captcha`, `POST /signup`, `GET /verify`, `POST /login`, `POST /refresh`, `POST /logout`, `GET /me`, `PATCH /me`, `POST /change-password`, `POST /forgot`, `POST /reset`, `DELETE /sessions/:sid`, `DELETE /account`, `POST /ws-ticket` (one-time ticket for the WebSocket).

## Passkeys — `/api/passkeys`

`POST /register/options`, `POST /register/verify`, `POST /login/options`, `POST /login/verify`, `POST /setup-link`, `POST /setup-link/redeem`, `DELETE /:id`.

## OpenID Connect (root paths)

`GET /.well-known/openid-configuration`, `GET /oauth/jwks`, `GET /oauth/authorize`, `POST /oauth/token`, `GET|POST /oauth/userinfo`, `POST /oauth/revoke`. Management under `/api/oauth`.

## Devices, approvals, transfers

| Area | Routes |
|---|---|
| `/api/devices` | `GET /`, `POST /pair/start`, `POST /pair/complete`, `PATCH /me`, `DELETE /:id` |
| `/api/approvals` | `POST /` (create), `GET /pending`, `GET /:id`, `GET /:id/wait` (long-poll), `POST /:id/decision` |
| `/api/transfers` | `POST /`, `GET /pending`, `GET /:id/download`, `POST /:id/ack` |

## Sync — `/api/sync/v2`

`GET /key`, `PUT /key`, `POST /key/rewrap`, `GET /changes`, `POST /changes`, `DELETE /`. Payloads are encrypted on the device; the server stores opaque blobs. Legacy: `GET|PUT /api/sync/:kind`.

## AI relay — `/api/ai`

- OpenAI-compatible chat completions: `POST /api/v1/chat/completions` (also `/api/chat`, `/v1/chat/completions`). Supports `stream: true` and tools.
- `POST /api/ai/stt` — multipart `audio` (+ optional `language`) → `{ text }`.

## Cairn Chat — `/api/chatbot`

| Method | Path | Purpose |
|---|---|---|
| GET | `/status` | Feature flags (vision, voice, TTS) |
| GET | `/threads?q=` | List threads (search with `q`) |
| POST | `/threads` | Create a thread |
| GET / PATCH / DELETE | `/threads/:id` | Read (with messages), rename/pin, delete |
| DELETE | `/threads` | Delete all threads |
| POST | `/threads/:id/messages` | Send a message and stream the answer (SSE) |
| GET | `/threads/:id/live?from=N` | Re-attach to a running answer from event `N` (SSE). `?status=1` returns `{ live, events, messageId, startedAt }` |
| POST | `/threads/:id/stop` | Stop the running answer |
| POST | `/upload` | Upload an image/file, returns an attachment id |
| GET | `/blob/:id`, `/file/:mid/:fid` | Download an image or generated file |
| POST | `/tts` | `{ text, voice? }` → `audio/mpeg` (ElevenLabs, multilingual). `503 no_tts` when not configured |
| POST | `/stt` | One spoken turn → text |
| POST / GET | `/context`, `/context/:id` | Share a browser page into chat |
| POST | `/client/:id` | Cairn Chat returns the result of a search/browse its Cairn browser ran for the current answer (`{result}` or `{error}`); answers a `{t:"client"}` stream event |
| POST | `/link`, `/link/redeem`, `/claim` | Sign Cairn Chat in from the browser; move guest chats into an account |
| GET / PUT | `/prefs` | Custom instructions, style, memory list |
| DELETE | `/memory/:id` | Forget one memory |

### Sending a message

`POST /api/chatbot/threads/:id/messages`

```json
{ "text": "Plan a 3-day Goa trip", "attachments": [{ "kind": "image", "id": "..." }], "regenerate": null, "editFrom": null }
```

The response is `text/event-stream`. Each `data:` line is one JSON event; comment lines (`: ping`) are heartbeats.

| `t` | Fields | Meaning |
|---|---|---|
| `start` | `messageId?`, `userMessageId?` | Turn accepted |
| `tool` | `id`, `name`, `label`, `state` (`run`/`done`/`error`), `error?` | A step in the thinking timeline |
| `sources` | `items[] {n,title,url,site,snippet}` | Web sources, cited inline as `[n]` |
| `text` | `d` | Next piece of the answer |
| `replace` | `text` | Replace the whole answer text |
| `card` | `card` | Weather / market / crypto card |
| `image` | `image` | Generated or found image |
| `artifact` | `artifact` | App, page, code or document with live preview |
| `file` / `files` | `file` / `items` | Generated downloadable file |
| `memory` | `facts[]` | Things Cairn will remember |
| `suggestions` | `items[]` | Follow-up suggestions |
| `title` | `title` | Thread title |
| `error` | `error`, `code?` | The turn failed |
| `done` | `messageId` | Answer saved; stream ends |

**Resuming:** count every event you apply (including `text`). After a disconnect call `GET /threads/:id/live?from=<count>`; the server replays from exactly that position and continues live. If the turn already finished, reload the thread with `GET /threads/:id`.

Limits: three answers in progress per user (`429 busy`), message text up to 60,000 characters, six attachments per message.

## Public

`POST /api/public/contact` — website contact form and Pro waitlist (honeypot + rate limit).
