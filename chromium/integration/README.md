# Integration

Bridge points between Chromium (C++), Kotlin UI and Rust core.
Status: interface scaffold only — the Chromium side of every bridge
below is a NOT COMPILED patch plan until the fork builds on a VPS
(docs/ROADMAP.md Phase 2+). Nothing here silently falls back to
Android WebView.

| Bridge | Kotlin side | Rust side | Chromium side (patch) |
|---|---|---|---|
| Engine / navigation | `ChromiumEngine.kt` — content view, navigation | Tab model state | `chrome_public_apk` fork build |
| Core commands | `RustBridge.kt` | `rust-core/src/jni.rs` — string command in, JSON state out | — |
| Proxy | Proxy manager UI, Keystore secrets | `proxy.rs` validates profiles, redacts passwords, latency test | `0001` ProxyConfigService bridge + 407 auth |
| Extensions | Manager UI, permission prompts, toolbar actions | `extensions.rs` manifest parse + risk scoring | `0002` extension system re-enabled (Kiwi-style) |
| DevTools | In-app inspector UI (CDP client) | Developer-mode setting | `0003` CDP socket, localhost only (docs/DEVTOOLS.md) |
| Privacy | Privacy center UI | `privacy.rs` policy defaults, clear-data plan | `0004` ContentSettings bridge (config/permissions.toml) |
| Downloads | Downloads UI, notifications | `downloads.rs` state machine | `0005` DownloadItem observer bridge |
| Branding | Launcher/about strings | — | `0006` name/icon/package `com.beeroom.browser` |

Rules that hold across every bridge:

- Rust owns policy/state, Chromium owns engine truth. If UI and
  Chromium disagree (proxy, permission, download state), the UI
  shows Chromium's value — never fake state.
- Secrets (proxy passwords, profile keys) live in Android
  Keystore-backed storage only; they never cross into config files,
  logs, or the Rust settings export.
- Bridges are small and explicit (JNI commands/JSON, observer
  events, CDP) so each patch stays minimal and rebase-survivable.
