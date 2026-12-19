# Proxy support in BeeRoom

> Status: **policy layer done, engine bridge not built.** The Rust core
> parses, validates, redacts and latency-tests proxy profiles today
> (`rust-core/src/proxy.rs`, covered by `cargo test`). Actually routing
> browser traffic needs Chromium patch
> `0001-proxy-config-service.patch` (currently a NOT COMPILED patch
> plan) on a VPS-built fork. Until then, no BeeRoom build routes
> traffic through a proxy — there is no APK yet at all.

## Supported proxy types (planned engine behaviour)

| Type | Auth | Notes |
|---|---|---|
| HTTP | Basic (407 challenge) | Plaintext to the proxy; HTTPS sites still TLS end-to-end via CONNECT |
| HTTPS (TLS to proxy) | Basic | Proxy connection itself encrypted |
| SOCKS4 | None (ident only) | Legacy; no auth, no IPv6, DNS resolved locally — leak risk, labelled as such |
| SOCKS5 | Username/password | DNS resolved at proxy (no local DNS leak) — must be verified, not assumed |
| PAC script URL | Per resolved proxy | `FindProxyForURL`; fetched over HTTPS where possible |
| System / Direct | — | Follow Android system proxy, or no proxy |

Per-profile configuration, switchable at runtime without restarting
the browser (that is the whole point of patch 0001 — command-line
`--proxy-server` is process-global and startup-only). Bypass list
(hosts that skip the proxy) is part of each profile.

## How the pieces fit

```
Rust core (proxy.rs)          Kotlin UI              Chromium (patch 0001)
────────────────────          ─────────              ─────────────────────
parse + validate profile  →   proxy manager UI   →   ProxyConfigService bridge
risk/labels (DNS leak etc.)   Keystore for secrets   observer notify, no restart
TCP latency test              profile picker         407 auth via Keystore
```

- **Passwords never touch config files or logs.** They live in
  Android Keystore-backed storage; the Rust layer only ever handles
  redacted profiles (`***` in every display/log path — tested).
- **Private tabs fail closed.** If a proxy profile is active and the
  proxy is unreachable, private tabs show an error instead of silently
  going direct. Regular tabs warn and let the user choose.
- **Already-open connections** keep their old route until they close
  (standard Chromium behaviour). The UI says so after a switch;
  new navigations use the new proxy.

## Honest limitations

- A proxy is not a VPN: only BeeRoom traffic is routed, other apps
  are unaffected, and the proxy operator can see connection metadata
  (and full plaintext for HTTP sites).
- SOCKS4 and HTTP proxies can leak DNS / metadata as noted above;
  the UI labels each profile with its leak profile instead of
  implying uniform safety.
- WebRTC: UDP paths must be checked per proxy type; if WebRTC would
  bypass the proxy, BeeRoom restricts it and says so in the UI
  (verification item in patch 0001, not yet done).
- Proxy *testing* in the Rust core is a TCP connect + latency check.
  It proves reachability, not that traffic is correctly routed —
  always verify with an IP-check page after switching.

## Config shape

Proxy profiles are part of BeeRoom settings (import/export TOML,
passwords excluded). Illustrative shape — final keys land with the
Phase 6 implementation and will be documented here when real:

```toml
# [[proxy_profiles]]            # illustrative, not yet parsed
# name = "Home SOCKS5"
# scheme = "socks5"             # http | https | socks4 | socks5 | pac
# host = "proxy.example.com"
# port = 1080
# bypass = ["localhost", "*.local"]
```

See also: `chromium/patches/0001-proxy-config-service.patch`,
`docs/ARCHITECTURE.md` §6, `docs/ROADMAP.md` Phase 6,
`docs/TROUBLESHOOTING.md` ("Proxy set but IP unchanged").
