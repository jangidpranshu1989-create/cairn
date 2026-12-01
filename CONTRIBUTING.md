# Contributing to Cairn

Thanks for helping make Cairn better. Bug reports, ideas, translations, docs and code are all welcome.

## Before you start

- Search [existing issues](https://github.com/jangidpranshu1989-create/cairn/issues) first.
- For anything bigger than a small fix, open an issue to discuss the idea before writing code.
- Security problems: please do **not** open a public issue. See [SECURITY.md](SECURITY.md).

## Setting up

Follow the [developer handbook](docs/DEVELOPMENT.md). [ARCHITECTURE.md](docs/ARCHITECTURE.md) explains where things live.

## Making a change

1. Fork the repo and create a branch from `main` (`fix/chat-scroll`, `feat/hindi-voice`).
2. Keep pull requests focused: one fix or feature per PR.
3. Match the surrounding style. Kotlin uses Compose idioms; JavaScript is plain modern JS with no build step on desktop.
4. Add or update tests where it makes sense:
   - server: `cd server && npm test`
   - desktop: `cd desktop && npm test`
   - Android: `cd android && ./gradlew testDebugUnitTest`, and record Paparazzi screenshots for UI changes.
5. Update docs (`README.md`, `docs/`, `CHANGELOG.md`) when behaviour changes.
6. Open a pull request and fill in the template. CI must pass.

## Commit messages

Short summary line in the imperative ("Fix chat scroll jumping"), a blank line, then the why if it isn't obvious.

## Principles

- **Never weaken safety.** The agent stops at payments, masks secrets before anything reaches a model, and hands logins, OTPs and CAPTCHAs back to the user.
- **No keys on devices.** Apps reach models through Cairn Cloud.
- **Every language matters.** Test Hindi and Hinglish, not just English.
- **Honest UI.** If something fails, say so clearly and offer a retry.

## License

By contributing you agree that your contributions are licensed under the [Apache License 2.0](LICENSE).

By taking part you also agree to follow our [Code of Conduct](CODE_OF_CONDUCT.md).
