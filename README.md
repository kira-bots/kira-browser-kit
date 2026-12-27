# Kira Browser Kit (`kira-bots/kira-browser-kit`)

Cross-platform Kotlin Multiplatform browser automation SDK unifying **Tier 1 on-device live browsers** (`WKWebView` on iOS, Android `WebView`, Desktop stub) and **Tier 2 remote server browsers** (`kira-cdp` over `kira-daemon`), complete with a Compose Multiplatform interactive takeover UI.

---

## 1. Role in the 9-Repository Ecosystem

| Module (Maven Coordinate) | Targets | Purpose |
| :--- | :--- | :--- |
| `dev.kira.browser:browser-core` | Android, Desktop JVM, iOS (`arm64`, `simulatorArm64`) | `BrowserSessionPort` SPI, `BrowserAction`, `BrowserPageSnapshot`, `BrowserSafety` SSRF/URL guards, `BrowserSecretsStore`, `BrowserJsScripts` |
| `dev.kira.browser:browser-local` | Android, Desktop JVM, iOS | `IosLiveBrowser` (bridges to Swift `KiraLiveBrowserBridge`), `AndroidLiveBrowser`, `DesktopLiveBrowser` |
| `dev.kira.browser:browser-remote` | Android, Desktop JVM, iOS | `DaemonBrowserAdapter`, `CompositeBrowserSessionPort` (auto-routes Phone vs Daemon targets + 1-tap cookie sync), `RemoteBrowserTakeoverPort` |
| `dev.kira.browser:browser-ui` | Android, Desktop JVM, iOS | `RemoteBrowserCanvas` (touch-to-CSS coordinate mapping, single-bitmap decoder, keyboard dismiss), `LiveBrowserBar` |

Sibling repos: `kirabot`, `kira-cdp`, `kira-daemon`, `kira-llm-kit`, `kira-security-kit`, `kira-mcp-kit`, `kira-agent-core`, `kira-ui-kit`.

---

## 2. Architecture & Data Flows

```text
Agent Tool Call (browser_open / browser_snapshot / browser_act)
        │
        ▼
CompositeBrowserSessionPort (browser-remote)
   ├── Target = PHONE  ──▶ IosLiveBrowser / AndroidLiveBrowser (browser-local)
   └── Target = DAEMON ──▶ DaemonBrowserAdapter ──(DaemonBrowserTransport)──▶ kira-daemon ──▶ kira-cdp
                                  ▲
                                  │ Take Control / Done Hand Back
                                  ▼
                         RemoteBrowserCanvas (browser-ui)
```

### Key Invariants
1. **Strict Target Isolation:** `Take Control` always routes to the active session's target (`DAEMON` → `RemoteBrowserCanvas`, `PHONE` → native WebView sheet) and never silently hijacks a daemon session onto the phone.
2. **LLM Blindness & Non-Blocking Teardown:**
   - Whenever `userHasControl == true`, `DaemonBrowserAdapter` immediately rejects `snapshot`, `act`, `screenshot`, and `navigateBack` with `BrowserError.Policy`.
   - `stopTakeover()` unconditionally clears local `userHasControl` and `sheetOpen` *before* awaiting `browser.takeover.stop` RPC so the UI never freezes on slow/rate-limited relays.
3. **Single-Bitmap Memory & Keyboard Hygiene (`RemoteBrowserCanvas`):**
   - Decodes JPEG frames strictly on `Dispatchers.Default`, retains at most one `ImageBitmap` (cleared on `DisposableEffect.onDispose`), and clears focus/hides software keyboards on canvas tap and `Done — Hand Back to Kira`.
4. **Stress-Tested Takeover Cycles:** `DaemonBrowserAdapterTest.repeatedTakeoverStartPollStopCyclesNeverFreezeOrLeakControl` validates 10 consecutive `startTakeover → pollTakeoverFrame → stopTakeover → snapshot` cycles with zero leaked locks or stuck blindness.

---

## 3. Zero-macOS Linux CI & Publishing

- Built and tested exclusively on **`ubuntu-24.04`** (`.github/workflows/ci.yml`), including iOS klib cross-compilation (`kotlin.native.enableKlibsCrossCompilation=true`).
- Pushing tag `vX.Y.Z` publishes all 4 modules to GitHub Packages (`https://maven.pkg.github.com/kira-bots/kira-browser-kit`).
- Consumed by `kirabot` via `kira-browser-kit = "0.1.1"` in `gradle/libs.versions.toml`.
