# Testing BeeRoom

> Honest status: the Rust core is tested today on any desktop.
> Everything Android/Chromium-side needs the VPS build + a device or
> emulator, and is **not** tested until those exist. Unimplemented
> features are never marked tested. See `tests/README.md` for the
> short version and ROADMAP.md for phase status.

## What runs today (no VPS, no device)

```sh
cargo test                    # rust-core unit + integration tests
cargo run -p beeroom-core -- demo
bash -n scripts/*.sh          # script syntax check
scripts/check-env.sh          # is this machine big enough to build?
```

Rust coverage (`rust-core/tests/core_tests.rs` + module tests):
proxy parsing/validation/password-redaction/latency-test plumbing,
tab model (open/close/restore/group/private), settings TOML
parse/serialise/validation, extension manifest parsing + permission
risk scoring, privacy defaults + clear-data plan, download state
machine, security helpers, JNI command handler.

## Test layers (as phases land)

| Layer | Tooling | Phase | Needs |
|---|---|---|---|
| Rust unit/integration | `cargo test` | Done | Any desktop |
| Script checks | `bash -n`, `scripts/check-env.sh`, `--dry-run` modes | Done | Any desktop |
| Chromium patch tests | Upstream targets, e.g. `chrome_public_test_apk` | 2+ | VPS |
| Android unit tests | JUnit (Kotlin), Rust via JNI harness | 3–4 | SDK |
| Android UI/instrumented | Compose test + Espresso, emulator | 4+ | SDK + emulator |
| Extension compat suite | Test extensions per API (see API-COMPATIBILITY.md) | 7 | Device + fork build |
| Manual device matrix | Real devices, checklist below | 10 | Devices |
| Performance/crash | Startup, tab memory, crash recovery drills | 10 | Devices |

## Manual checklist (per release candidate, Phase 10+)

Browsing core:
- [ ] Cold start, restore session, tab open/close/switch/group
- [ ] Private tab: no history, no extension, wiped on exit
- [ ] Bookmarks/history/downloads survive restart and app update
- [ ] Desktop mode, text scaling, find-in-page, share, default-browser role

Engine features (each maps to a patch — test the negative case too):
- [ ] Proxy: HTTP/SOCKS5/auth/PAC switch without restart, IP check,
      DNS-leak check, private fail-closed (patch 0001, PROXY.md)
- [ ] Extensions: unpacked + .crx install, permission prompt,
      disable actually stops it, private isolation (patch 0002)
- [ ] DevTools: desktop attach works; socket absent when developer
      mode off; LAN connection refused (patch 0003, DEVTOOLS.md)
- [ ] Privacy: third-party cookies blocked, HTTPS-only upgrade,
      permission ask/remember/revoke, clear-data verified (patch 0004)
- [ ] Downloads: pause/resume/cancel, kill-app-mid-download resume,
      danger prompt, duplicate names (patch 0005)
- [ ] Branding: launcher/about/notifications say BeeRoom, credits
      credit Chromium, UA matches documented decision (patch 0006)

Themes/UI:
- [ ] AMOLED/dark/light + each accent preset, contrast spot-check
- [ ] Glass on/off on a low-end device (scroll jank check)
- [ ] Theme import rejects invalid tokens by name

## Rules

- A feature is "tested" only when its checklist row passed on a real
  build; scaffold/stub code is never reported as passing.
- Every patch in `chromium/patches/` carries its own verification
  list in its header; those lists feed this checklist when the patch
  becomes real.
- Regressions found on device get a Rust/unit test where the logic
  lives in the core, so they stay fixed without a device.
- Record device, Android version, BeeRoom version (incl. Chromium
  base) and result for every manual run; "works on my phone" without
  versions is not a test report.
