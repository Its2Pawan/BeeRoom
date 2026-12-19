# Implementation Status (honest)
| Feature | Status |
|---|---|
| Rust core logic (bookmarks/history/downloads/proxy/extensions/settings/theme/privacy/session/search) | Done, 52 tests pass |
| Android Compose UI all screens | Scaffold code-complete, not compiled (no SDK here) |
| Chromium engine integration | Needs VPS compile, interface placeholder fails loudly |
| Real browsing / APK | Needs VPS, not done |
| Extension runtime in engine | Patch plan only, needs VPS |
| Proxy in Chromium networking | Rust logic done, engine patch plan only |
| DevTools live data | UI done, CDP wiring needs engine |
| Downloads via engine | Logic + UI done, engine hooks pending |
| Search engines (DuckDuckGo default, Brave, Mojeek, SearXNG custom instance, Google/Bing optional) | Done in Rust + Android settings UI |
| Engine mode: Chromium (full) vs Light / without Chromium | Option done in Rust + UI, honestly labeled; neither engine linked yet (Chromium needs VPS, Light needs prebuilt/system engine link) |
No silent WebView fallback anywhere — Light mode is an explicit user
choice, labeled "not full Chromium" in the UI.
