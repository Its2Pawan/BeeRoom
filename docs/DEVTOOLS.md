# DevTools in BeeRoom

> Status: **designed, not implemented.** Needs Chromium patch
> `0003-devtools-cdp-localhost.patch` (currently a NOT COMPILED patch
> plan) plus the in-app inspector UI (Roadmap Phase 8). No DevTools
> endpoint exists in any BeeRoom build today, because no BeeRoom APK
> exists yet. This document is the contract for how it will work.

## How it works (when built)

Chromium already speaks the DevTools Protocol (CDP) — the same
protocol desktop Chrome DevTools uses. BeeRoom does not invent a
debug protocol; it gates and exposes Chromium's own endpoint two ways:

1. **Desktop inspection** — connect a desktop Chrome to BeeRoom:
   ```sh
   adb forward tcp:9222 localabstract:chrome_devtools_remote
   # then open chrome://inspect on the desktop and pick the BeeRoom tab
   ```
   Full DevTools: Elements, Console, Network, Sources, Application.
2. **In-app inspector** — a Compose UI inside BeeRoom talking CDP over
   the local socket: console (log + evaluate), DOM tree, network
   request list, local/session storage and cookies viewer. Breakpoints
   and source-level debugging in-app are a later phase; desktop attach
   covers that from day one.

## Security rules (non-negotiable)

A reachable CDP endpoint is full control of the browser: read any
page, read cookies, evaluate arbitrary JavaScript in any tab. So:

- **Localhost / abstract socket only.** Never `0.0.0.0`, never LAN,
  never a forwarded port by default. The bind address is hard-checked
  in the patch, not trusted from a preference.
- **Developer mode gates it.** Default OFF in release builds. Turning
  developer mode off closes the socket; it does not merely hide UI.
- **Consent prompt** when an external client attaches while BeeRoom is
  in the foreground ("Allow DevTools connection?"), unless the user
  explicitly disabled the prompt in developer settings. Connections
  are recorded in the privacy center.
- **Private tabs are not listed** to external clients by default;
  including them requires an explicit developer-mode opt-in.
- **Host/Origin validation stays on** (Chromium's DNS-rebinding
  protection for the WebSocket handshake is not weakened for
  convenience).

If any of these cannot be met on the pinned Chromium branch, the
endpoint does not ship. Convenience never outranks this list.

## What the in-app inspector will and will not do

| Capability | Planned | Notes |
|---|---|---|
| Console log + JS evaluate | Phase 8 | `Runtime` / `Console` CDP domains |
| DOM / Elements tree, inspect element | Phase 8 | `DOM` + `Overlay` domains |
| Network request list (URL, status, timing) | Phase 8 | `Network` domain |
| Storage viewer (local/session, cookies) | Phase 8 | `Storage` / `Network.getCookies` |
| View page source | Phase 8 | `Page.getResourceContent` |
| Breakpoints, step debugging in-app | Later | Use desktop `chrome://inspect` |
| Performance tracing in-app | Later | Desktop DevTools meanwhile |
| `chrome.debugger` extension API | Unsupported | See API-COMPATIBILITY.md |

## Troubleshooting (future builds)

- **Nothing at `chrome://inspect`:** developer mode is off, or the
  `adb forward` is missing. Check both before suspecting the patch.
- **Socket exists while developer mode is off:** that is a security
  bug, not a feature. Report it; see PRIVACY-SECURITY.md.
- **Private tab missing from target list:** by design (see above).

See also: `chromium/patches/0003-devtools-cdp-localhost.patch`,
`docs/ARCHITECTURE.md` §6, `docs/ROADMAP.md` Phase 8.
