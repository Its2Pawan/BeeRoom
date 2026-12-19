# Privacy & security in BeeRoom

> Status: **policy + defaults defined; enforcement needs the Chromium
> fork.** Defaults live in `config/permissions.toml`; policy logic is
> in the Rust core (`privacy.rs`, `security.rs`, tested). Enforcement
> inside the engine needs patch `0004-content-settings-privacy.patch`
> (currently a NOT COMPILED patch plan). Nothing in this document is
> claimed as shipped behaviour until a build exists and is tested —
> see ROADMAP.md for phase status.

## Principles

1. **Honest labels.** If a protection is off or unavailable (e.g. Safe
   Browsing without Google API keys), the UI says so. No fake shields.
2. **No silent phone-home.** No metrics/UMA, no variations/field-trial
   fetching, no sync sign-in in v1. First-run network traffic should
   be only what the user asked for (verifiable via PROXY.md dogfood).
3. **Secrets in Keystore.** Proxy passwords and profile secrets use
   Android Keystore-backed storage. Never in TOML config, never in
   logs, never hardcoded. Import/export excludes secrets.
4. **Permissions are asked, never silently granted** — site
   permissions and extension permissions alike. Extension installs
   are risk-scored by the Rust core; High/Critical (e.g. `<all_urls>`,
   `webRequestBlocking`) always prompts in plain language.
5. **Private mode means private.** Private tabs: separate profile,
   no history, extensions off unless per-extension opt-in, downloads
   leave no history entry, data wiped on exit, DevTools does not list
   private targets by default, proxy fails closed (see PROXY.md).

## Default site permissions

From `config/permissions.toml` (enforced via Chromium ContentSettings
once patch 0004 lands). First-run defaults; user changes always win:

| Setting | Default | Notes |
|---|---|---|
| Third-party cookies | Block | Per-site allow available; some embeds/logins will break — one-tap per-site relax |
| Tracking protection | On | Third-party cookie blocking + Chromium state partitioning/bounce-tracking defences via flags |
| HTTPS-only mode | On | HTTP upgrades or interstitial; per-site exception |
| Camera / microphone / location | Ask | Android runtime permission AND site permission must both pass |
| Notifications | Ask | Per-origin, revocable |
| Popups | Block | Per-site allow |
| JavaScript | Allow | Per-site block available |

## What BeeRoom does not do (v1, explicitly)

- **No Google account sync.** No sign-in, no synced history/passwords.
  Local import/export (TOML/JSON) instead.
- **No Safe Browsing** unless Google API keys + service terms are in
  place. Without them: local blocklists only, labelled as such.
  Dangerous-download warnings then rely on local heuristics only.
- **No built-in VPN.** Proxy support (PROXY.md) routes BeeRoom
  traffic only and is labelled with its real leak profile.
- **No telemetry.** No UMA, no crash upload by default. If crash
  reporting is ever added, it will be opt-in and documented here first.
- **No fingerprinting theatre.** UA stays Chromium-compatible (sites
  break otherwise); whether a BeeRoom UA token is added is an explicit
  decision recorded in patch 0006 — either way it is documented, and
  BeeRoom does not claim anti-fingerprinting it does not implement.

## Security-sensitive surfaces

| Surface | Rule | Where |
|---|---|---|
| DevTools/CDP | Localhost only, developer-mode gated, consent prompt, private targets hidden | DEVTOOLS.md, patch 0003 |
| Extensions | Permission prompts, risk scoring, private-mode isolation, signed .crx or labelled developer mode | EXTENSIONS.md, patch 0002 |
| Proxy auth | Keystore only, never logged, fail-closed in private mode | PROXY.md, patch 0001 |
| Downloads | Danger prompts kept, never auto-open, MediaStore/SAF destinations | patch 0005 |
| Signing keys | Off-repo, never committed; losing the key breaks user updates | VPS-BUILD.md |
| Patch provenance | Every patch header records origin + licence; GPL code is never silently absorbed | chromium/patches/ |

## Reporting a problem

Until a public repo exists (see README "GitHub" note), report privacy
or security issues to the maintainer directly. Once public: use the
repo's private security advisory flow, not a public issue, for
anything exploitable (especially: CDP reachable off-localhost, private
data leaking into regular profile/history, secrets in logs/config).
