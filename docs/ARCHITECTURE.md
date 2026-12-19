# BeeRoom Browser — Architecture (Phase 1: research + verified approach)

> Status: **Phase 1 complete, scaffold built. No APK exists yet.**
> Compiling Chromium needs a big build machine (see §7). The machine this
> scaffold was written on (~1.5 GHz shared CPU, ~8 GB RAM) cannot compile
> Chromium — that is a hardware fact, not a code problem. Nothing in this
> repo silently substitutes Android WebView for Chromium.

## 1. The honest core problem

"Chromium-based Android browser with real extensions" is not an app you
write against a library. Chromium on Android is not shipped as a stable
embeddable SDK. Every real Chromium Android browser (Brave, Kiwi, Bromite/
Cromite, Vanadium, Vivaldi) is a **fork of the full Chromium tree** with
their own patches, built with GN/Ninja, rebased onto new Chromium releases
forever. BeeRoom must do the same. Budget for maintenance, not just v1.

## 2. Chromium Android integration options (evaluated)

| Option | What it is | Extensions? | Verdict for BeeRoom |
|---|---|---|---|
| **Full Chromium fork** (Brave/Kiwi/Cromite model) | Fork `chromium/src`, patch `chrome/android`, build `chrome_public_apk` target | Yes, with patches (§3) | **Chosen.** Only route to real extensions + full browser control |
| Content Shell (`content_shell_apk`) | Minimal test shell over `//content` | No (no `//chrome` layer, no extension system) | Useful Phase-2 smoke test that the toolchain works; not a product |
| Cronet | Chromium networking stack as a library | No UI, no rendering, no extensions | Only for the network layer of other apps. Not a browser |
| AwContents / WebView provider | The engine behind Android System WebView | No. WebView has no extension APIs, limited settings, Google-controlled updates | **Rejected.** This is the "WebView imitation" the spec forbids |
| GeckoView (Firefox engine) | Mozilla's embeddable engine, real extension support (WebExtensions subset) | Partial, real | Not Chromium. Listed only as the fallback if Chromium fork maintenance proves impossible |
| Prebuilt Chromium artifacts | Third-party builds (e.g. Cromite/Bromite releases) | Depends on build | Acceptable for prototyping UI against a real engine; not shippable as BeeRoom (signing, updates, trust) |

**Decision:** fork Chromium, track a stable branch, keep BeeRoom patches in
`chromium/patches/` as a quilt-style series applied on top, exactly like
Cromite does. Start from Cromite's patch set as a reference for de-Googling
and privacy defaults (it is GPL-3.0 — check licence compatibility before
copying any patch; reading for reference is fine, copying obligates GPL).

## 3. Why extensions need fork patches

Desktop Chromium extensions live in `//chrome/browser/extensions` and the
`//extensions` component, wired into the desktop `Browser`/`Profile` model.
Android Chrome compiles most of that out: `chrome/android` has no extension
UI, no `ExtensionService` in the shipped configuration, and many APIs
(`chrome.tabs`, `chrome.windows`, `chrome.contextMenus`) assume desktop
window concepts.

Kiwi Browser proved it can be done: they re-enabled the extension system on
Android with a large patch series (extension service, toolbar actions,
options pages, `chrome.tabs` mapped to Android tab model). That patch series
is the single hardest part of BeeRoom and the main rebase burden.

Realistic API plan (report unsupported honestly, never fake):
- Phase A (with Kiwi-style patches): `chrome.storage`, `chrome.runtime`,
  `chrome.cookies`, `chrome.webRequest` (blocking subset), content scripts
  via `chrome.scripting`.
- Phase B: `chrome.tabs` (mapped), `chrome.downloads`, `chrome.bookmarks`,
  `chrome.notifications`, `chrome.contextMenus` (long-press menu).
- Probably never / degraded: `chrome.windows`, devtools extensions,
  native messaging, `chrome.debugger` UI.
- Install sources: unpacked (developer mode) + `.crx` sideload first.
  Chrome Web Store install requires Google's store client + signing checks;
  Kiwi used a store workaround that broke repeatedly. Do not promise it.

The Rust `extensions` module in this scaffold models manifests, permission
risk scoring and enable/disable state — the policy layer. The actual
extension *runtime* is Chromium C++ enabled by patches.

## 4. Rust core + JNI

- Rust owns application logic: tabs model, proxy profiles, settings,
  privacy policy, downloads metadata, extension policy, storage schema.
- Built with **cargo-ndk** (`cargo ndk -t arm64-v8a build --release`),
  producing `libbeeroom_core.so`, loaded from Kotlin via JNI.
- JNI surface is deliberately small and string/JSON-based at the boundary
  (see `rust-core/src/jni.rs`): commands in, JSON state out. This avoids
  brittle per-field JNI and lets the same core be unit-tested on desktop
  (`cargo test` runs today — see README).
- Async: Tokio is planned for proxy testing / download bookkeeping, but the
  scaffold core is **std-only, zero dependencies** so it compiles anywhere
  and audits cleanly. Add crates only when a phase needs them.
- Storage: SQLite schema is defined in `rust-core/src/storage.rs`
  (tabs, history, bookmarks, downloads, proxy_profiles, extensions,
  settings). On Android, open it via rusqlite (bundled) in Phase 3, or via
  AndroidX SQLite from Kotlin with Rust owning the schema — decide in Phase 3
  after measuring APK size.

## 5. UI: Compose vs Slint

| | Jetpack Compose (Kotlin) | Slint (Rust) |
|---|---|---|
| Chromium view embedding | Native: Chromium Android views are Android `View`s; Compose `AndroidView` hosts them directly | Slint renders its own surface; embedding a Chromium `View` inside it is not a supported path |
| Material You, gestures, accessibility | First-class | Partial |
| Rust-everywhere purity | UI in Kotlin, logic in Rust | All Rust |
| Hiring/docs | Huge ecosystem | Small |

**Decision: Compose for UI, Rust for logic.** Forcing Slint would fight the
Chromium view hierarchy — exactly the "incompatible framework" trap the spec
warns against. Premium black/white + AMOLED + glassmorphism is a Compose
theme (`android/.../ui/Theme.kt`), with a theme editor writing
`config`-style values the Rust settings module validates.

## 6. Proxy, DevTools, privacy — how they really hook in

- **Proxy:** Chromium reads proxy config from the `Profile`'s
  `ProxyConfigService` / command-line `--proxy-server` and PAC via
  `--proxy-pac-url`. BeeRoom patches expose a JNI/Kotlin bridge to set
  per-profile proxy (HTTP/HTTPS/SOCKS4/SOCKS5 + auth via
  `LoginDelegate`/auth handler). Rust module parses/validates/tests proxy
  profiles (TCP connect + latency, no password logging); Chromium does the
  actual networking. Changing proxy on a live profile needs the patch —
  command-line-only would need a restart.
- **DevTools:** Chromium already speaks DevTools Protocol. BeeRoom enables
  `--remote-debugging-port` **bound to localhost only**, and ships an
  in-app inspector UI talking CDP over the local socket (console, DOM,
  network, storage). Never bind 0.0.0.0. Breakpoints/source debugging in-app
  is a later phase; `chrome://inspect` from a desktop works from day one.
- **Privacy:** third-party cookies, site permissions, tracking protection
  are Chromium `ContentSettings`/`HostContentSettingsMap` — exposed through
  the same bridge, policy defaults owned by Rust `privacy` module.
  Safe Browsing needs Google API keys + service terms; without them, ship
  local blocklists and say so. Android Keystore for proxy passwords and
  profile secrets; never hardcode keys.

## 7. Realistic build machine (VPS) specs

Chromium Android release build, arm64:

| Resource | Minimum | Comfortable |
|---|---|---|
| CPU | 8 cores | 16–32 cores (EPYC/Xeon) |
| RAM | 32 GB (with swap, `-j8`) | 64 GB |
| Disk | 200 GB SSD (source ~35 GB, out/ 60–120 GB per config) | 400 GB NVMe |
| First build | 6–14 h on minimum | 1.5–3 h |
| Incremental | 20–90 min | 5–20 min |
| Monthly cost (typical VPS) | ~US$60–120 | ~US$150–350 |

Use `ccache`/`sccache` + `use_remoteexec=false`, `is_component_build=false`
for release, `symbol_level=0` to save disk/RAM. Scripts in `scripts/` are
memory-aware: they read RAM/CPU and cap Ninja parallelism so a small VPS
swaps instead of OOM-killing the link step (the final `chrome` link is the
RAM peak — thin LTO off on small machines).

A ~8 GB RAM / shared-CPU VM (like the one this scaffold was authored on)
**cannot** link Chromium. It can build and test the Rust core and the
Kotlin UI against a prebuilt engine for prototyping.

## 8. Milestones with effort estimates (one experienced dev)

| Phase | Deliverable | Estimate |
|---|---|---|
| 1 | Architecture + scaffold (this repo) | done |
| 2 | Chromium fork builds `chrome_public_apk` on VPS, BeeRoom branding, installs & browses | 1–2 weeks (mostly build infra) |
| 3 | Rust core via JNI wired to Kotlin; settings/tabs persist in SQLite | 1 week |
| 4 | Navigation + tab manager UI (Compose), bookmarks/history/downloads | 2–3 weeks |
| 5 | Premium UI, themes, theme editor, start page | 1–2 weeks |
| 6 | Proxy manager (Rust policy + Chromium bridge patch) | 1 week |
| 7 | Extensions: Kiwi-style patches, manager UI, permission prompts | 4–8 weeks, highest risk |
| 8 | DevTools in-app UI over localhost CDP | 2–3 weeks |
| 9 | Privacy/security center, Keystore, clear-data | 1 week |
| 10 | Performance, crash recovery, tests on real devices | 2 weeks |
| 11 | Release signing, update channel, docs | 1 week |

Total to a credible v1: **~4–6 months** part-time-equivalent, then ongoing
Chromium rebase work every 4 weeks (stable cadence) — that rebase is the
real long-term cost, especially the extension patches.

## 9. What is real in this scaffold vs stub

Real, compiling, tested (Rust, std-only):
- Proxy profile parsing/validation (`http/https/socks4/socks5`, auth,
  PAC URL), password redaction, TCP latency test.
- Settings TOML parse/serialise + validation (theme, accent, search engine).
- Tab model (open/close/restore/group/private), session snapshot format.
- Extension manifest parsing + permission risk scoring + enable state.
- Privacy policy defaults + clear-data plan.
- Download model (state machine, progress, speed).
- SQLite schema + migrations list.

Scaffold / stub (code-shaped, not functional yet):
- Android Gradle project + Compose screens (start page, address bar, tabs)
  — compiles only once Android SDK + engine AAR exist on the VPS.
- `ChromiumEngine.kt` interface — implementation arrives with the fork.
- JNI exports — signatures defined, bodies return core JSON; linking into
  the APK happens in Phase 3.
- Chromium patches folder — empty series with instructions; patches are
  written against a checked-out Chromium tree on the VPS, not here.

## 10. Engine mode: with Chromium or without (user choice)

Settings > Browser > Engine offers two modes; the user's mood decides:

- **Chromium (full)** — BeeRoom's own Chromium fork. Extensions,
  DevTools CDP and proxy-in-engine live here. Needs the big VPS build
  (§7); cannot compile on low-RAM machines.
- **Light / without Chromium** — a prebuilt / system engine fallback
  so BeeRoom can build and run on low-RAM machines (and GitHub
  Actions-class runners). **Honest label: Light is NOT full
  Chromium.** No Chromium extensions, no DevTools CDP, no
  proxy-in-engine in this mode, and the UI says so next to the toggle.
  It is an explicit user choice, never a silent substitution.

Rust: `settings::EngineMode` (`chromium` | `light` in TOML,
`browser.engine_mode`). Android: `EngineMode` enum in Models.kt,
selector in Settings > Browser, `LightEngine` placeholder in
ChromiumEngine.kt that fails loudly until a prebuilt engine is linked.

## 11. Search engines

DuckDuckGo is the default. Built-in options, in this order:
DuckDuckGo, Brave Search, Mojeek, SearXNG (user's own instance URL
via `browser.searxng_instance`, public instance as starting point),
then Google and Bing as optional choices for users who want them.
Startpage/Wikipedia/YouTube/GitHub keyword engines also ship.
Rust: `search::builtin_search_engines`, `Settings::set_search_engine`,
`Settings::set_searxng_instance`. Android: Settings > Search.
