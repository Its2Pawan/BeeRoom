# Chromium patches

BeeRoom is a Chromium fork; this folder is its patch series, applied
on top of a pinned Chromium stable branch in the order listed in
[`series`](series) by `scripts/build-chromium.sh` (quilt-style, like
Cromite). The Chromium checkout itself lives outside the repo
(`$CHROMIUM_DIR`, default `~/chromium`) because it is ~35 GB.

## Current state: patch plans, NOT COMPILED

Every patch below is currently a **placeholder**: a detailed header
(target Chromium files, change needed, Kiwi/Bromite reference
approach, risk/rebase notes, verification list) plus a stub diff
skeleton, clearly marked `NOT COMPILED / PLACEHOLDER`.
`scripts/build-chromium.sh` skips placeholder patches with a warning
instead of applying stub diffs. Real hunks are written on the VPS
against a checked-out tree (docs/VPS-BUILD.md, Roadmap Phase 2+);
when a patch becomes real, remove its NOT COMPILED marker and keep
its header up to date.

| Patch | Purpose | Risk |
|---|---|---|
| `0001-proxy-config-service.patch` | Per-profile proxy bridge (HTTP/HTTPS/SOCKS4/SOCKS5/PAC + auth) | Medium |
| `0002-extension-system-android.patch` | Re-enable extension system on Android (Kiwi-style) | **High** — main rebase burden |
| `0003-devtools-cdp-localhost.patch` | DevTools/CDP endpoint, localhost only, consent-gated | Small code, high security stakes |
| `0004-content-settings-privacy.patch` | ContentSettings bridge + privacy defaults, de-Google | Medium |
| `0005-download-manager-hooks.patch` | Download events → BeeRoom UI/Rust state, MediaStore policy | Medium-low |
| `0006-branding-beeroom.patch` | Name, icon, package id `com.beeroom.browser` (applied last) | Low, easy to miss a spot |

## Rules for real patches

- One logical change per patch; minimal, upstream-shaped hunks.
  Prefer new BeeRoom files over editing upstream logic where a hook
  exists — small diffs survive the ~4-week stable rebase.
- Every header records **origin + licence**. Chromium is BSD-style;
  Cromite/Bromite patches are GPL-3.0 (copying one makes the combined
  work GPL); Kiwi patches need per-file licence checks. Reference
  reading is fine; silent copying is not.
- Keep the verification list in each header current; it feeds
  `docs/TESTING.md` when the patch becomes real.
- Update `series` in the same commit as any new/split patch
  (0002 is expected to split into 0002a, 0002b, ...).
- Never weaken a security invariant to make a patch apply:
  CDP stays loopback-only, proxy passwords stay in Keystore,
  extension permission prompts stay mandatory.
