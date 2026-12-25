# Changelog

All notable changes to Cairn (browser for desktop and Android, Cairn Chat and Cairn Cloud). Versions follow the browser release tag; Cairn Chat has its own version in brackets where it changed. Full notes and downloads are on [GitHub Releases](https://github.com/jangidpranshu1989-create/cairn/releases).

## [Unreleased] (Kairo 1.1.0)

- Kairo has a calmer, cozier look: warm "Raat Chai" dark theme and a soft paper light theme, and a lamp-lit corner on Today that changes with morning, day, evening and night. The mascot lives in it, with soft shading and blinking, and it sleeps late at night.
- Voice now uses Kairo's own in-app mic, not Google's speech service. A live waveform shows while you talk, Kairo stops by itself when you pause, and you can cancel anytime. Silence is never sent.
- New 2x2 home screen widget: one tap to talk, one tap to chat.
- If Kairo ever closes unexpectedly, Today shows what happened next time, with a button to share the report.
- Fixed: the status bar icons now follow Kairo's theme, content no longer hides under the tab bar, and the tab bar hides while the keyboard is open.
- Today shows your next calendar event.
- Kairo now calls the browser just "the browser" and the AI service "Kairo Cloud".

## [4.1.0] — 2026-12-25

- AI now uses your own Groq, NVIDIA NIM and Gemini keys (Settings → AI). If one provider is down, rate-limited or cuts off mid-answer, Cairn switches to the next one instantly and the answer continues from where it stopped. Fallback order is configurable, and failing providers are cooled down so they are skipped quickly.
- Groq models updated (gpt-oss-120b, qwen3.8-27b, gpt-oss-20b); vision uses qwen3.8-27b.
- New Developer tools (menu → Developer tools): Console with JS eval, Elements with pick-on-page and live HTML/style editing, Network log with timings and copy as cURL, Storage (local, session, cookies), Sources, Performance, a full Eruda inspector and USB remote debugging.
- Fixed: signing in with GitHub, Google and other OAuth providers from other apps now returns to the app that asked. Cairn can act as a Custom Tabs browser, popups for sign-in open correctly and app redirects are no longer silently dropped.

## [4.0.1] — 2026-12-17 (Kairo 1.0.1)

- Kairo no longer closes ("Kairo keeps stopping") when you send the first message in a new chat.

## [4.0.0] — 2026-12-17 (Kairo 1.0.0)

- New app: Kairo, a proactive personal agent for Android (Today, Chat, Tasks, Make, You), released alongside the browser as Kairo-Android.apk. It shows a morning brief and calendar-conflict alerts, keeps long-term goals, has memory you can forget item by item or all at once, gives each connected app read-only or send access, and asks for approval (showing destination, recipients and total) before anything risky. Payments use UPI only; trading and bank transfers are always blocked. Every action is in an audit log.
- Kairo integration: the Kairo agent app (signed with the same key) can use the browser bridge for live web search and browsing on your phone, with your own logins and region. Each step's screenshot shows live in Kairo's chat, and Kairo asks for your fingerprint before clicking anything that pays.
- Browser bridge: new `type` action fills a field found by its label, placeholder or name (and can submit), new `scroll` and `read` actions, and unknown actions now return a clear error.

## [3.9.7] — 2026-12-01 (Cairn Chat 1.8.1)

- Cairn Search is more accurate: DuckDuckGo and Bing results are merged and ranked by agreement and source quality, the top 5 pages are read, and answers follow strict "only what the sources say" rules. When nothing reliable is found, a fallback card offers deep research, Google, Bing, Wikipedia or a rephrase instead of guessing. The agent's web_search retries once with a simpler query and then asks you how to continue.
- Long screenshots no longer include the "Thinking" panel or live preview; only the page is captured.
- Translation works again and supports 46 languages (Hindi, Bengali, Tamil, Telugu, Marathi, Gujarati, Kannada, Malayalam, Punjabi, Urdu and more, plus Hinglish). A new language picker remembers your choice, translates long pages in fast parallel batches with an AI fallback, and can show the original.
- Mind maps redesigned: two-sided professional layout with curved links, pinch-zoom and pan, collapse/expand branches, notes, outline view, full screen, and save as a sharp PNG, copy or share.
- Tabs manage themselves: tabs unused for 14 days (configurable: never, 1, 3, 7, 14 or 30 days), duplicate tabs and spare blank tabs are closed automatically. A banner in the tab switcher and Settings → Tabs let you restore them.
- Cairn Pro: Monthly ₹199, 6 months ₹999 or Annual ₹1,799, paid with UPI (8529418454@fam) through GPay, PhonePe, Paytm, BHIM or any UPI app. It is a one-time payment with no auto-debit, and renewing early adds to your remaining time. If the UPI app doesn't report the result, you can activate Pro with the 12-digit UPI reference number. Each payment is sent to Cairn Cloud and to support by email so it can be matched.
- Browsing stays free. Only the AI agent has a daily limit on the free plan: 5 agent tasks and 25 AI answers (chat, summaries, mind maps, circle to search). Pro removes the limit, with a fair-use cap of 200 tasks a day. Translation, Cairn Search, reader and downloads are free and unlimited.
- New Support & contact screen: email jangid.pranshu1989@gmail.com, WhatsApp or call +91 85294 18454, tip with UPI, and send bug reports that include your app version.
- Cairn Chat: fixed "Couldn't share the page: The coroutine scope left the composition" when using "Ask Cairn Chat about this page". The share now survives the screen switch, retries once, and if the upload still fails the page title and link are added to your message.

## [3.9.6] — 2026-12-01 (Cairn Chat 1.8.0)

- Cairn browser integration: when Cairn Chat and the Cairn browser (same signing key) are on the same phone, web_search and browse run on the phone through the browser — Cairn Search plus the top articles, and a real background WebView for open/click/site search/back with a screenshot. Only public sites are opened; the server falls back to its own search and browser if the phone is slow or offline.
- New interactive widgets on Android and web: formulas (grouped sheet, search, try-it sliders), match (pairs game), order (sequence puzzle), mindmap (expandable branches) and fill (fill in the blanks with options and explanations). "Explain / samjhao / teach me" questions now get a short explanation plus 1-2 fitting widgets.
- Fixed: Cairn no longer writes fake progress like "[Searching the web…]" or offers "Chahe toh main PDF bana du?" without doing it. Such replies are caught, discarded and redone with the real tool; file requests call create_file straight away.

## [3.9.5] — 2026-12-01 (Cairn Chat 1.7.0)

- Live browsing: share any link and Cairn opens it, clicks links and buttons, uses the site's search and goes back, reading the live page each step. A Gemini-style preview card shows a screenshot of the page and what it just did. Runs with a real Chromium when `CAIRN_BROWSER_PATH` is set (Docker: `--build-arg WITH_BROWSER=1`), otherwise over plain HTTP.
- Flashcards for any topic, A to Z: progress bar, flip, swipe right/left (or Know it / Again), hints, examples, pronunciation with a speaker button, shuffle, a final score and "review missed".
- Widget JSON written without a code fence now renders as the widget instead of raw text (server, web and Android). Calculators support sin/cos/tan (radians and degrees), inverse trig, cbrt and hypot.
- Voice: works without an ElevenLabs key through a free cloud voice; Hinglish is converted to Devanagari so it is pronounced naturally; retries a dropped sentence and recovers after a bad minute instead of going silent; the phone's voice picks the best installed Indian voice; Cairn Live shows word-by-word captions.

## [3.9.4] — 2026-12-01 (Cairn Chat 1.6.0)

- Answers no longer vanish or look frozen: streams resume at the exact event after a dropped connection, and a turn-level heartbeat keeps slow finishes alive.
- Cairn Chat: Gemini-style live thinking panel with steps, elapsed time and the sites being read; folds into "Thought for Ns".
- Cairn Chat: bolder Inter type, premium home with fun starters, favicon source cards, thumbs up/down, smoother follow-scroll, redesigned home-screen widgets.
- Cairn talks more naturally: less scripted openers and endings, callbacks to earlier details, a few crisp options when a request could go several ways.
- macOS: `.dmg` and `.zip` builds are attached to every release again (the release job now uploads all platforms together).
- Desktop: Hindi and other languages read aloud with Cairn Cloud's multilingual voice when the OS has no voice for them (e.g. Hindi on Linux).
- New docs (architecture, API, developer guide), community files, issue/PR templates, desktop unit tests and a stream-replay regression test.

## [3.9.3] — 2026-11-30

- Photo answers start much faster: most photo questions go straight to the vision model.
- Hinglish chats stay in Hinglish instead of slipping into English.
- Play tic-tac-toe right inside the chat (web and Android), with score and replay.
- Cairn is more playful: riddles, 20 questions, antakshari, quick quizzes.
- Widget JSON never shows up as raw code anymore.

## [3.9.2] — 2026-11-30

- Answers keep going in the background. Send a message and leave the app. The answer still finishes, you get a notification, and the new home-screen widget shows the last reply.
- Word-by-word streaming. Answers flow in word by word with a soft fade, like ChatGPT, and half-written formatting no longer flashes on screen.
- New frosted-glass design. Blurred glass bars and composer sit over soft animated lights. Real blur needs Android 12 or later.
- Photo replies fixed. Big photos are shrunk before they are sent, so image questions get answers again.
- New Intelligent UI widgets.

## [3.9.1] — 2026-11-29

- Fingerprint sign-in for Cairn Chat. Sign in once in the Cairn browser. After that, "Continue with Cairn browser" in Cairn Chat asks for your fingerprint, face or screen lock and signs you in without a password.
- Passkey first if needed. If the browser isn't signed in yet, Cairn Account sign-in (passkey or password) opens in the browser. Then go back to Cairn Chat and tap again.
- Clear server messages. When Cairn Cloud is offline (503) or busy (429), you now get a readable message instead of a bare error code.

## [3.9.0] — 2026-11-29

- Cairn Chat is now its own Android app. Download `Cairn-Chat-Android.apk` below. It's a native app with live web and news answers with sources, weather, market and crypto cards, Word/PDF/Excel/PowerPoint downloads,
- Connected to the browser, like Grok and X. Sign in to Cairn Chat with one tap from the Cairn browser. "Ask Cairn Chat about this page" in the browser menu now opens the app with the page attached, and links in chat
- Works from anywhere. Share text, links or photos to Cairn Chat from any app, or select text and choose "Ask Cairn Chat". Chats sync with Cairn Chat on the web.
- Verified both ways. The browser and Cairn Chat check each other's signing key before sharing a sign-in or a page.

## [3.8.0] — 2026-11-29

- Cairn Chat. A full AI chat at `/chat` on Cairn Cloud that talks naturally in your language (Hindi and Hinglish too), with chats in a sidebar you can search, pin and rename.
- Live answers. Web and news search with source cards, today's trending topics, and live cards for weather, Nifty/Sensex, stocks and crypto.
- Files and artifacts. Creates Word, PDF, Excel, PowerPoint, CSV and Markdown files, and opens code, web pages, React apps, SVG and Mermaid diagrams in a live preview panel with versions and "Ask Cairn to fix".
- Images and attachments. Generates images, and reads the photos, PDFs, Word, Excel and code files you attach, paste or drop in.
- Built into the browser. "Cairn Chat" and "Ask Cairn Chat about this page" in the desktop menu (Ctrl+Shift+K), right-click menu and new tab page, and in the Android menu. The page is shared securely and the chat ope

## [3.7.0] — 2026-11-29

- Internal pages stay internal. Websites can no longer open or navigate to Cairn's settings, passwords or account pages, and links from outside the app can't sign Cairn in to a different account.
- Safer permissions. Camera, microphone and similar permissions are granted automatically only to Cairn's own pages.
- Safer autofill. Saved passwords are offered only on secure (https) pages, and card and address autofill skips hidden or off-screen fields.
- Passkeys scoped correctly. A site can't create passkeys for a whole public domain such as github.io or co.in.
- Honest payment approvals. The approval card shows the total from the checkout page and the real site, with a warning if the agent's figure or shop name doesn't match.

## [3.6.1] — 2026-11-23

- Circle to ask answers your question. Asking about a selection (for example "which engine is this?" on a Wikipedia article) is now a normal conversation with web search. It never restarts or continues an earlier tas
- Every new task starts fresh. Earlier finished or stopped tasks no longer leak into a new request.
- Replies in your language. Much better Hinglish detection for short messages, and Cairn mirrors the language, script and tone of your latest message.
- More natural chat. No "Certainly!" or "Great question", and the answer stays in view while it streams unless you scroll up.
- Enter adds a new line. Messages are sent only with the send button (Ctrl+Enter also sends on desktop).

## [3.6.0] — 2026-11-23

- Right after you create a Cairn Account (Android, desktop or web), Cairn offers to create a passkey. Next time you sign in with your fingerprint, face or screen lock, no password needed.
- New Sign in with a passkey button on Android. Settings > Account has Create a passkey and opens passkey management already signed in.
- The apps only accept an account sign-in hand-off that comes from the Cairn Account page itself.
- Downloads grouped by Today, Yesterday and date, with search, live speed and time left.
- A menu on every file: Open, Show in folder, Share / Send to phone, Copy download link, Download again, Remove from list, Delete file.

## [3.5.2] — 2026-11-23

- Accurate stock checks: stock is read only from the product page's buy box (Add to Cart / Buy Now vs Currently unavailable), including Amazon's. In-stock products are no longer reported as out of stock based on sear
- Clean carts: before checkout, Cairn checks that only the items you asked for in this task are in the cart. If anything is left over from earlier, it asks whether to remove or keep it.
- OTP and login safety: Cairn never asks for an OTP, password or CAPTCHA in chat. You enter it on the page yourself, reply "done", and the task continues.
- Cleaner answers: only the result is shown, with no step-by-step narration and no internal notes, and only the sources actually cited are listed.
- Website: the site always shows the latest version.

## [3.5.1] — 2026-11-23

- Cairn keeps a journal of every page and check it made during a task, never reopens a page it already checked or one that was out of stock, and notices when it stops making progress. It changes approach, then takes the
- Product pages are checked for stock, including the selected colour or size, so the agent tries another variant or moves on.
- Shopping with requirements (budget, capacity, wattage, brands, no refurbished) starts with a price comparison and skips renewed or open-box listings.
- Steps show which product or search is being opened.
- [Android APK](https://github.com/jangidpranshu1989-create/cairn/releases/download/v3.5.1/Cairn-Android.apk)

## [3.5.0] — 2026-11-23

- Conversation mode: talk to Cairn about anything: casual chat, explanations, writing, code, maths, studies, advice and plans. Replies stream in live and keep the whole conversation in mind.
- Smart routing: everyday messages get a conversational answer; browser work (compare prices, add to cart, open a site, summarize this page) goes to the agent. If a chat turns into a task, Cairn hands it over by itse
- Live answers: news, prices, scores and weather are checked on the web and cited inline.
- Memory: Cairn remembers lasting facts you share (name, city, preferences). View, remove, clear or turn it off in Settings → AI → Memory. Never used in Incognito.
- [Android APK](https://github.com/jangidpranshu1989-create/cairn/releases/download/v3.5.0/Cairn-Android.apk)

## [3.4.1] — 2026-11-23

- Automatic updates on Android. Cairn checks for new versions every few hours, downloads them in the background, verifies them and installs them when you're not using the app. On Android 12+ no taps are needed after
- Desktop updates check every 4 hours, download in the background and install when you close Cairn (Windows and Linux AppImage).
- Cairn Cloud: no more crash when an AI answer is interrupted; the live connection accepts only short-lived tickets and limits message size; pending phone transfers are capped per account; sign-in no longer reveals w
- Security: saved cards and addresses are only offered on the main page (never in ads or frames); internal desktop functions can't be called from web pages.

## [3.4.0] — 2026-11-21

- Faster pages on Android: instant Back/Forward (back/forward cache), prerendered links open instantly, early connections while you type or touch a link, and database work moved off the screen thread
- Passkeys: sites like GitHub detect Cairn's passkey support, and your Cairn passkey shows above the keyboard on the username field
- Download manager: 4 parallel connections for big files, safe resume (If-Range), automatic retries, and paused downloads continue when the network is back, even after a restart
- Security: pairing links/QR carry a one-time secret and always ask before pairing, https-only servers, payment approvals signed by the phone's secure hardware, pairing-code guessing blocked
- Desktop: the agent can't press Enter on checkout without your approval, can only send files from Cairn's Downloads folder, and fallback approvals are clearly marked

## [3.3.0] — 2026-11-21

- Sends only a random install id and counts like app opened, search made or agent started, plus Cairn version, OS version, language and time zone
- Never the sites you visit, page titles, searches or anything you type
- Turn it off any time: Settings → Privacy → Share anonymous usage stats
- Includes all 3.2.1 fixes (faster page loads, GTM/GA sites fixed, UPI/payment links, per-site Shield)

## [3.2.1] — 2026-11-21

- Pages open right away, the safety check runs in the background
- Sites using Google Tag Manager / Analytics no longer hang or show blank (Shield surrogate)
- New: turn Shield off for one site
- Payment, UPI and WhatsApp links open their app; bank payment pages and payment pop-ups work
- Fewer accidental pull-to-refresh, no page jump when a load finishes

## [3.2.0] — 2026-11-20

- "Add to cart" stops at the cart. Cairn skips Buy now. The payment card appears only when you ask to pay, on the checkout or payment page.
- One exact amount on the approval card, taken from the store's checkout total.
- Voice works with the agent. Every mic button sends your Hindi, Hinglish or English command to the assistant. If something fails, you now see an error.
- Message actions: Copy, Edit and Send again on your messages; Copy and Retry on errors; selectable answer text.
- New 3D home: a tilting glass orb, an aurora background, a bento grid and smooth motion. Motion turns off when your phone's animations are off.

## [3.1.0] — 2026-11-20

- One-minute setup on first launch (also shown once after this update): name, mobile, email, delivery address (PIN code fills city and state), Cairn Account or an account on this phone only. Every step can be skipped.
- New home screen: personal greeting, one big composer with Search / Agent switch, voice and send, a "Delivering to" chip, Continue cards, cleaner shortcuts and a 2 × 2 task grid.
- On-device OCR removed; the vision model reads photos, circled areas and finds buttons. The APK no longer includes Google ML Kit.
- More reliable AI: if a network answers Cairn Cloud's normal request with 404, the same request is retried streamed (tool calls included).
- Settings → AI → Test AI connection: checks Cairn Cloud and every backup AI from your phone, shows what answered and the exact failure reason, and copies a report.

## [3.0.3] — 2026-11-20

- AI keeps working when Cairn Cloud can't be reached: after your own keys, the app calls keyless Kilo Gateway (NVIDIA Nemotron) → OVHcloud AI Endpoints → Pollinations directly.
- Cairn Cloud chain: Groq → NVIDIA NIM → Gemini → OpenRouter → Kilo → OVHcloud → Pollinations.
- LLM7 removed (it now requires a token and always answered 429).
- Free vision fallback for image questions.
- The no-AI reply now says whether the item reached your cart.

## [3.0.2] — 2026-11-20

- Cairn now wakes its cloud server as soon as the app opens. If the server is still starting (Render's free tier answers 404 while it wakes), Cairn waits for it patiently, about 40 s, with a "Waking up Cairn Cloud…" st
- Shopping works even with no AI at all: "mere liye iphone 17 find kr flipkart and add to cart kr de" finds the product on the device, compares the stores, adds the pick from the store you named to the cart and opens che
- New home-screen shortcut icons (New tab, Private tab, Ask Cairn Assistant).
- The dock now shows the full word "Assistant".
- The desktop app gets the same patient retries.

## [3.0.1] — 2026-11-20

- Add to cart in one go: "Add X from Vijay Sales to my cart" works first time. After comparing prices Cairn adds the best pick, or the store you named, straight away. It does this even when the AI is busy.
- Stores on mobile data: 18 s timeouts for Flipkart and Croma. Amazon loads with the standard Chrome for Android identity.
- Uploads: image and file uploads work on Product Hunt, X and Gmail, including multiple files and the camera.
- Safer payments: autopay uses the total shown on the checkout page. If it is missing or doesn't match what the AI read, Cairn asks for your fingerprint.
- Safe Browsing: on in Android tabs, and insecure content is blocked on https pages.

## [3.0.0] — 2026-11-20

- See the release notes.

## [2.7.0] — 2026-11-20

- See the release notes.

## [2.6.0] — 2026-11-20

- See the release notes.

## [2.5.0] — 2026-11-20

- See the release notes.

## [2.4.1] — 2026-11-20

- See the release notes.

## [2.4.0] — 2026-11-20

- See the release notes.

## [2.3.0] — 2026-11-20

- Continue with Cairn: one Cairn Account works on any phone or computer (OAuth 2.0 / OpenID Connect), with one-tap sign-in in the Cairn browser and a `cairn-auth.js` SDK for your own sites.
- Built-in AI, no API key needed.
- Security & privacy: Safe Browsing warning pages, a per-site permissions manager, Secure DNS (DoH), and clearing browsing data by time range.
- Autofill: encrypted, synced cards and addresses.
- Downloads: pause/resume, notifications, speed/ETA and category filters.

## [2.1.0] — 2026-11-19

- Type a site's name ("youtube", "amazon kholo", "open flipkart") and Cairn opens the site directly, with no search page in between.
- Cairn Search: Cairn's own results page with a streamed AI answer, numbered citations linking to each source, related searches and follow-ups. No third-party branding.
- Two independent indexes run in parallel, so results still load when one is slow or blocked.
- Factual answers come from a live web search and cite their sources inline, with an "N sources" list.
- Attach photos, camera shots and files (PDF, Word, PowerPoint, Excel, text, code). Images and scanned pages are read by the vision model.

## [2.0.0] — 2026-11-19

- Live store-by-store price comparison with skeleton loaders, image fallbacks and trust scores
- Checkout Magic: your encrypted delivery profile fills name, email, phone and address after sign-in, then stops at the payment page for your approval
- Coupon and bank-offer finder (HDFC, SBI, ICICI…) matched to the cards you save
- Swarm: up to three sub-agents in parallel (e.g. flight + hotel + cab for one trip), combined into one plan
- @tab mentions, Circle to act (long-press the Cairn stone), price-drop and back-in-stock alerts

## [1.1.0] — 2026-11-19

- Saarthi-Android.apk: Android 8.0+ (enable "Install unknown apps" the first time)
- Saarthi-linux-x64.AppImage / .deb: Linux x64
- Saarthi-source.zip: full source (Android, desktop, server, website)
- SHA256SUMS.txt: checksums
- Bottom address bar with swipe to switch tabs, a tab grid, private tabs, history, bookmarks, downloads, find in page, reader mode and add to home screen

## [analytics-v1.0.1] — 2026-11-21

- See the release notes.
