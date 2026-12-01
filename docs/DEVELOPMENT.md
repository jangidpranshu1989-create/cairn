# Developer handbook

Everything you need to run, test and ship Cairn locally.

## Requirements

| Tool | Version | For |
|---|---|---|
| Node.js | 20+ (CI uses 22) | server, desktop |
| JDK | 17 | Android |
| Android SDK | platform 35, build-tools 35 | Android |
| Python | 3.9+ | website generator |

## Repository layout

See [ARCHITECTURE.md](ARCHITECTURE.md) for how the pieces fit together and [API.md](API.md) for the server API.

## 1. Server (Cairn Cloud)

```bash
cd server
cp .env.example .env        # set JWT_SECRET (openssl rand -hex 32); AI keys are optional
npm ci
node src/index.js           # http://localhost:8787
```

Useful `.env` values for local work:

- `CAPTCHA_DEV_ANSWER=1` — accept a fixed CAPTCHA answer in tests.
- `DATA_DIR=/tmp/cairn-data` — throwaway SQLite database.
- `GROQ_API_KEY` — fastest answers and photo understanding. Without any key the server uses keyless gateways.
- `ELEVENLABS_API_KEY` — natural, multilingual voice for Cairn Live and read-aloud. Optional since 3.9.5: without it the server speaks through a free cloud voice (Hindi/Hinglish converted to Devanagari first so it sounds natural).
- `CAIRN_BROWSER_PATH` (or `CHROME_PATH`) — path to a Chromium/Chrome binary. Enables live browsing with real clicks, site search and page screenshots. Without it, the `browse` tool still opens pages and follows links over plain HTTP. The Docker image installs one with `--build-arg WITH_BROWSER=1`.
- `JINA_API_KEY` — optional. Reader fallback for JavaScript-only pages that return no text over plain HTTP.

Tests:

```bash
npm test                                                     # unit tests (node:test)
DATA_DIR=/tmp/sdata CAPTCHA_DEV_ANSWER=1 PUBLIC_URL=http://localhost:8787 node src/index.js &
BASE=http://localhost:8787 node test/chatbot-smoke.mjs       # smoke tests against a running server
```

## 2. Desktop browser

```bash
cd desktop
npm ci
npm start          # or: npm run dev (opens DevTools)
npm test           # unit tests: agent loop guard, price filter, release config
```

Point the app at your local server in **Settings → Phone & sync → Cairn Cloud URL**, or start it with `CAIRN_SERVER=http://localhost:8787`.

Installers (`dist/`): `npm run dist:win`, `npm run dist:mac`, `npm run dist:linux`. macOS builds must run on a Mac.

## 3. Android (browser and Cairn Chat)

```bash
cd android
echo "sdk.dir=$ANDROID_HOME" > local.properties
CAIRN_ALLOW_DEBUG_SIGNING=1 ./gradlew :app:assembleDebug :chat:assembleDebug
./gradlew testDebugUnitTest                          # unit tests
./gradlew -Pshots :chat:recordPaparazziDebug         # UI screenshots, no emulator needed
```

Screenshots land in `chat/src/test/snapshots/images/` (and `app/...` for the browser). Use `-PcairnServer=http://10.0.2.2:8787` to point a debug build at a server on your computer from the emulator.

## 4. Website

```bash
python3 tools/build_site.py
cd website && python3 -m http.server 8080
```

## Releasing

1. Bump versions: `desktop/package.json` (+ `package-lock.json`), `android/app/build.gradle.kts` (browser) and, if Cairn Chat changed, `android/chat/build.gradle.kts`. The desktop test checks that the desktop and Android browser versions match.
2. Add an entry to [CHANGELOG.md](../CHANGELOG.md) and the README "What's new".
3. Merge to `main`, then tag: `git tag v3.9.5 && git push origin v3.9.5`.
4. CI builds every platform and the `release` job attaches all files (Windows, macOS, Linux, both APKs, update manifests) to the GitHub release. It fails loudly if any platform is missing.

Signing secrets (optional): `CSC_LINK` / `CSC_KEY_PASSWORD` for Windows/macOS, `ANDROID_KEYSTORE_B64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD` for Android.

## Debugging tips

- Chat streams: `curl -N -H "Authorization: Bearer $TOKEN" "$BASE/api/chatbot/threads/$ID/live?from=0"` shows the raw event stream.
- `GET /api/health` reports version and storage backend.
- Desktop logs: run `npm run dev` and open DevTools for the UI; main-process logs print to the terminal.
