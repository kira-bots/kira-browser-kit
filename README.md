# kira-browser-kit

Standalone Kotlin Multiplatform (KMP) + Compose Multiplatform (CMP) library for safe AI-driven local and remote live browsers, extracted from [`kira-bots/kirabot`](https://github.com/kira-bots/kirabot).

## Modules (`dev.kira.browser`)

- **`:browser-core`** — `BrowserSessionPort`, `BrowserResult`/`BrowserError`, SSRF-safe `BrowserUrlGuard`, EN+AR `BrowserActionClassifier`, decoupled `BrowserSecretsStore`, and `BrowserJsScripts` accessibility snapshot + action engine.
- **`:browser-local`** — Tier 1 on-device live browser adapters (`AndroidLiveBrowser` backed by Android `WebView`, `IosLiveBrowser` + Swift `WKWebView` bridge, `DesktopLiveBrowser`).
- **`:browser-remote`** — Tier 2 authenticated remote server browser adapter (`DaemonBrowserAdapter`, `CompositeBrowserSessionPort`, `RemoteBrowserTakeoverPort`) over a minimal 2-method `DaemonBrowserTransport` interface.
- **`:browser-ui`** — Compose Multiplatform `RemoteBrowserCanvas` (single-bitmap screencast renderer, tap/drag CSS coordinate mapping, masked password input, passkey handoff), `decodeJpegToImageBitmap` (`Android` / `Desktop` / `iOS`), and `LiveBrowserBar`.

## License

Apache-2.0 — see [LICENSE](LICENSE).
