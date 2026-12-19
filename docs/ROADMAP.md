# BeeRoom roadmap

> Status key: **done** = built and verified · **scaffold** = code/docs
> shaped, not functional end-to-end · **needs-VPS** = blocked on a
> build machine that can compile Chromium (8 cores / 32 GB RAM /
> 200 GB SSD minimum, see VPS-BUILD.md) · **planned** = designed only.
> Nothing moves to "done" without a test or a running build behind it.

## Phase status

| Phase | Deliverable | Status | Estimate* |
|---|---|---|---|
| 1 | Architecture + scaffold (this repo): Rust core, Compose UI skeleton, docs, scripts, patch plans | **done** (scaffold) | — |
| 2 | Chromium fork builds `chrome_public_apk` on VPS, branding (patch 0006), installs & browses | **needs-VPS** | 1–2 weeks |
| 3 | Rust core via JNI wired to Kotlin; settings/tabs persist (SQLite) | scaffold | 1 week |
| 4 | Navigation + tab manager UI (Compose), bookmarks/history/downloads UI | scaffold | 2–3 weeks |
| 5 | Premium UI, themes + theme editor, start page | scaffold (tokens done) | 1–2 weeks |
| 6 | Proxy manager: Rust policy (done) + Chromium bridge (patch 0001) | scaffold / needs-VPS | 1 week |
| 7 | Extensions: Kiwi-style patches (0002), manager UI, permission prompts | planned / needs-VPS | 4–8 weeks, highest risk |
| 8 | DevTools in-app UI over localhost CDP (patch 0003) | planned / needs-VPS | 2–3 weeks |
| 9 | Privacy/security center (patch 0004), Keystore, clear-data | scaffold / needs-VPS | 1 week |
| 10 | Performance, crash recovery, device-matrix testing (TESTING.md) | planned | 2 weeks |
| 11 | Release signing, update channel, public docs/repo | planned | 1 week |

\* One experienced developer, after the VPS exists. Total to a credible
v1: ~4–6 months part-time-equivalent (ARCHITECTURE.md §8), then
Chromium rebase work every ~4 weeks forever — the extension patches
make that rebase the real long-term cost.

## What "done" means right now, precisely

Done and verifiable on any desktop:
- Rust core: tabs, proxy profiles, settings, extension policy,
  privacy defaults, downloads model, storage schema — `cargo test`.
- Docs: architecture, extensions, VPS build, troubleshooting,
  DevTools, proxy, privacy/security, theming, testing, this roadmap,
  API compatibility.
- Patch *plans* for all six Chromium patches (headers + stub diffs,
  clearly marked NOT COMPILED) with an apply-order `series` file.
- Build scripts: memory-aware, syntax-checked, with `--help` /
  `--dry-run` where destructive, plus `scripts/check-env.sh`.

Not done, and not claimed:
- **No APK.** Chromium has never been compiled for BeeRoom.
- No working extension runtime, proxy routing, DevTools endpoint,
  or download engine — those are Chromium-side and need the fork.
- Android UI is a scaffold; it compiles only once SDK + engine exist.

## Sequencing rules

1. Phase 2 before everything engine-shaped. If `chrome_public_apk`
   does not build and browse on the VPS, no later phase is real.
2. Branding (0006) and privacy defaults (0004) ride along with
   Phase 2; proxy (0001) and downloads (0005) next; extensions
   (0002) get their own long phase; DevTools (0003) any time after 2.
3. Every Chromium stable bump: rebase patch series, run TESTING.md
   checklist, record conflicts per patch header. Skipping rebases
   compounds; two skipped milestones usually means a rewrite of 0002.
4. No feature is announced from scaffold code. README's feature table
   is updated only from tested builds.

## Risks that can change this roadmap

- **No VPS / underpowered VPS** — everything engine-side stalls.
  `scripts/check-env.sh` gives the honest verdict for a machine.
- **Extension patch cost** — if Kiwi-style re-enablement proves
  unmaintainable on the pinned branch, fallback options are
  MV3-only subset or (last resort) GeckoView, which is not Chromium
  and would be a product decision, not a silent swap.
- **MV2 removal** on the pinned branch limits which extensions can
  run; API-COMPATIBILITY.md tracks the honest table.
- **Licence** — adapting GPL (Cromite/Bromite) patches would make
  the combined work GPL; patch headers track provenance to keep
  that a deliberate choice, never an accident.
