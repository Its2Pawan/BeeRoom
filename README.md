# BeeRoom Browser

Premium, customizable, Chromium-powered Android browser with a Rust
core: true-black AMOLED / dark / light themes with glass surfaces and
user accents, real Chromium extensions (Kiwi-style), per-profile
proxy (HTTP/HTTPS/SOCKS4/SOCKS5/PAC), a localhost-only DevTools
inspector, and privacy-first defaults — with honest labels wherever
a protection is off or unavailable.

BeeRoom is a **fork of Chromium**, not a WebView wrapper. Chromium on
Android is not an embeddable SDK; every real Chromium Android browser
(Brave, Kiwi, Cromite, Vanadium) is a maintained fork with its own
patch series. BeeRoom follows that model: a small, documented patch
series on a pinned Chromium stable branch, a Kotlin/Jetpack Compose
UI, and application logic (tabs, proxy profiles, settings, extension
policy, privacy, downloads) in a tested Rust core. This project never
silently substitutes Android WebView for Chromium.
See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the full reasoning.

## Honest status

**Phase 1 (architecture + scaffold) is done. There is no APK yet.**
Chromium has never been compiled for BeeRoom. Compiling it needs a
large build machine — that is a hardware fact, not a code problem:

| Resource | Minimum | Comfortable |
|---|---|---|
| CPU | 8 cores | 16–32 cores |
| RAM | 32 GB | 64 GB |
| Disk | 200 GB SSD (source ~35 GB, `out/` 60–120 GB) | 400 GB NVMe |
| First build | 6–14 h | 1.5–3 h |

Run `scripts/check-env.sh` for an honest verdict on any machine.
A small VM (≤8 GB RAM) can build and test the Rust core and prototype
UI, but cannot link Chromium. Roadmap with per-phase status
(done / scaffold / needs-VPS): [docs/ROADMAP.md](docs/ROADMAP.md).

## Feature status

| Feature | Status |
|---|---|
| Rust core: tabs, proxy profiles, settings, extension policy, privacy defaults, downloads model, storage schema | ✅ Done, tested (`cargo test`, 52 tests) |
| Search engines: DuckDuckGo default, Brave Search, Mojeek, SearXNG (own instance), Google/Bing optional | ✅ Done in Rust core + settings UI |
| Engine mode choice: Chromium (full) vs Light / without Chromium (prebuilt/system engine, low RAM) | ✅ Option in Rust + UI, honestly labeled; engines not linked yet |
| Docs: architecture, proxy, DevTools, privacy, theming, testing, roadmap, API compatibility | ✅ Done |
| Chromium patch plans (0001–0006, headers + stub diffs) | 📝 Written, **NOT COMPILED** placeholders |
| Build scripts (memory-aware, `--help`/`--dry-run`, env check) | ✅ Done, syntax-checked |
| Theme tokens (AMOLED/dark/light, accent presets, glass, gradients) | ✅ Tokens defined; editor scaffold |
| Android UI (Compose: start page, address bar, tabs) | 🚧 Scaffold |
| Chromium fork builds & browses (`chrome_public_apk`) | ⛔ Needs VPS (Phase 2) |
| Extensions runtime (`chrome.*` APIs) | ⛔ Needs VPS + patch 0002 (Phase 7) |
| Proxy routing in engine | ⛔ Needs VPS + patch 0001 (Phase 6) |
| DevTools in-app inspector | ⛔ Needs VPS + patch 0003 (Phase 8) |
| Privacy enforcement in engine | ⛔ Needs VPS + patch 0004 (Phase 9) |
| Download engine hooks | ⛔ Needs VPS + patch 0005 |
| BeeRoom branding in APK | ⛔ Needs VPS + patch 0006 |
| Release APK / update channel | ⛔ Planned (Phase 11) |

Extension API plan, honestly graded supported/planned/unsupported:
[docs/API-COMPATIBILITY.md](docs/API-COMPATIBILITY.md).

## Architecture

```
┌──────────────────────────────────────────────────────────────┐
│  Android app (Kotlin + Jetpack Compose)        android/      │
│  Start page · address bar · tabs · theme editor · settings   │
│  Proxy manager · extension manager · DevTools inspector UI   │
└──────────────┬───────────────────────────┬───────────────────┘
               │ JNI (commands / JSON)     │ Android Views + JNI
┌──────────────▼──────────────┐  ┌─────────▼───────────────────┐
│  Rust core        rust-core/│  │  Chromium fork   chromium/  │
│  tabs · proxy profiles      │  │  pinned stable branch +     │
│  settings · extension policy│  │  patch series 0001–0006:    │
│  privacy · downloads model  │  │  proxy bridge · extensions  │
│  storage schema (SQLite)    │  │  DevTools CDP · privacy     │
│  std-only, zero deps, tested│  │  downloads · branding       │
└─────────────────────────────┘  └─────────────────────────────┘
        config/*.toml  ·  ui/themes/*.toml  (shared contracts)
```

Rust owns policy and state; Chromium owns rendering, networking and
the extension runtime; Compose owns pixels. Bridges are deliberately
small and documented per patch in `chromium/patches/`.

## What works today (any desktop)

```sh
cargo test                     # Rust core: tabs, proxy, settings,
                               # extensions, privacy, downloads, JNI
cargo run -p beeroom-core -- demo
scripts/check-env.sh           # can this machine build Chromium?
bash -n scripts/*.sh           # script syntax check
scripts/build-chromium.sh --dry-run   # print the VPS build plan
```

## Build on a VPS

Prerequisite: 8+ cores / 32+ GB RAM / 200+ GB SSD (see table above).
Full guide: [docs/VPS-BUILD.md](docs/VPS-BUILD.md).

```sh
git clone <beeroom-repo> && cd beeroom-browser
scripts/check-env.sh           # honest verdict first
scripts/setup-vps.sh           # toolchain: Rust, JDK 17, depot_tools
export PATH=$HOME/depot_tools:$HOME/.cargo/bin:$PATH

# 1. Chromium fork (first run: fetch ~35 GB, build hours)
CHROMIUM_BRANCH=refs/branch-heads/<stable> scripts/build-chromium.sh

# 2. Rust core for arm64
export ANDROID_NDK_HOME=$HOME/chromium/src/third_party/android_toolchain/ndk
scripts/build-rust.sh

# 3. Android app
export ANDROID_HOME=$HOME/Android/Sdk
scripts/build-android.sh

# 4. Collect APKs + checksums into dist/
scripts/package-apk.sh
```

Note: all six patches are currently NOT COMPILED placeholders, so
step 1 today produces a stock Chromium `chrome_public_apk` toolchain
smoke test, not BeeRoom — the script says so when it happens.
Placeholder patches are skipped automatically; real hunks are written
against the checked-out tree on the VPS, in `series` order.

Release signing: keystore stays off-repo, referenced via
`android/keystore.properties` (gitignored). Losing it breaks user
updates. See [docs/VPS-BUILD.md](docs/VPS-BUILD.md).

## Project structure

```
beeroom-browser/
├── README.md                  this file
├── Cargo.toml                 Rust workspace
├── config/
│   ├── default.toml           appearance + browser defaults (import/export)
│   └── permissions.toml       site-permission + privacy defaults
├── rust-core/                 Rust application logic (std-only, tested)
│   ├── src/                   tabs, proxy, settings, extensions,
│   │                          privacy, downloads, security, storage, jni
│   └── tests/                 integration tests
├── android/                   Kotlin + Jetpack Compose app (Gradle)
│   └── app/src/main/java/com/beeroom/browser/
│       ├── MainActivity.kt
│       ├── core/              RustBridge.kt (JNI)
│       ├── engine/            ChromiumEngine.kt (fork interface)
│       └── ui/                BrowserScreen, StartPage, TabsScreen, Theme
├── chromium/
│   ├── BUILD.md               fork build notes + patch series overview
│   ├── patches/               0001–0006 patch plans + series (apply order)
│   └── integration/           C++ ↔ Kotlin ↔ Rust bridge points
├── ui/themes/default.toml     theme tokens: modes, accents, glass, gradients
├── scripts/                   check-env, setup-vps, install-dependencies,
│                              build-chromium, build-rust, build-android,
│                              package-apk, clean (all --help capable)
├── docs/                      ARCHITECTURE, ROADMAP, VPS-BUILD, EXTENSIONS,
│                              API-COMPATIBILITY, PROXY, DEVTOOLS,
│                              PRIVACY-SECURITY, THEMING, TESTING,
│                              TROUBLESHOOTING
└── tests/README.md            test layers + where they live
```

## Documentation

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — why a fork, Rust/JNI, Compose, build specs, milestones
- [docs/ROADMAP.md](docs/ROADMAP.md) — phases with done/scaffold/needs-VPS status
- [docs/VPS-BUILD.md](docs/VPS-BUILD.md) — VPS specs, build pipeline, signing
- [docs/EXTENSIONS.md](docs/EXTENSIONS.md) · [docs/API-COMPATIBILITY.md](docs/API-COMPATIBILITY.md) — extension plan + honest `chrome.*` table
- [docs/PROXY.md](docs/PROXY.md) · [docs/DEVTOOLS.md](docs/DEVTOOLS.md) — proxy types/leaks; CDP localhost-only rules
- [docs/PRIVACY-SECURITY.md](docs/PRIVACY-SECURITY.md) — defaults, what BeeRoom does not do, secret handling
- [docs/THEMING.md](docs/THEMING.md) — AMOLED/glass/gradient token contract
- [docs/TESTING.md](docs/TESTING.md) · [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md)

## GitHub

> Placeholder: this repo is not published yet. When it is, replace
> this section with the repository URL, clone instructions, issue /
> security-advisory links, and contribution notes (patch provenance
> and licence rules in `chromium/patches/README.md` apply to every
> contribution). Do not push signing keys, keystore properties, or
> proxy credentials — they are gitignored for a reason.

## Licence

BSD-3-Clause for BeeRoom code. Chromium is BSD-style licensed.
Bromite/Cromite patches are GPL-3.0: reading them for reference is
fine, copying a hunk makes the combined work GPL — every patch header
in `chromium/patches/` records origin + licence so that stays a
deliberate choice. Kiwi patches: check per-file before adapting.
BeeRoom is an independent project, not affiliated with or endorsed
by Google; "Chrome" is a Google trademark and is not the product name.
