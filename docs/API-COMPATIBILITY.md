# Extension API compatibility (`chrome.*`)

> Honest status: **no extension API works today.** There is no BeeRoom
> APK and no compiled extension runtime. This table is the plan and
> the contract: what will be supported, in which phase, and what will
> remain unsupported — so nobody (including future BeeRoom marketing)
> claims compatibility that does not exist. Runtime = Chromium C++
> extension system re-enabled by patch 0002 (Kiwi-style); policy =
> Rust `extensions` module. See EXTENSIONS.md for install/permission
> rules and ROADMAP.md Phase 7.

Status key: **Planned A** = first extension phase · **Planned B** =
second wave, mapped onto Android concepts · **Degraded** = partial,
differences documented · **Unsupported** = will fail visibly, never
silently fake-succeed.

| API | Status | Notes |
|---|---|---|
| `chrome.storage` (local) | Planned A | LevelDB-backed, per-extension |
| `chrome.storage.sync` | Degraded | Sync-as-local: stored on device only, no Google sync (PRIVACY-SECURITY.md) |
| `chrome.runtime` | Planned A | Messaging, `onInstalled`, `getURL`, id/manifest access |
| `chrome.cookies` | Planned A | Subject to site-permission + host permissions |
| `chrome.webRequest` | Degraded | Blocking subset where branch allows; MV3 direction is `declarativeNetRequest` |
| `chrome.declarativeNetRequest` | Planned A | Preferred MV3 blocking/filtering path |
| `chrome.scripting` | Planned A | Content-script injection, `executeScript` |
| Content scripts (manifest-declared) | Planned A | Isolated worlds, `run_at` timings |
| `chrome.action` / `browserAction` popups | Planned A | Popup rendered as bottom sheet; badge text supported |
| Options pages | Planned A | Rendered in tab/sheet |
| `chrome.tabs` | Planned B | Mapped to Android tab model; no window ids beyond a single synthetic window |
| `chrome.downloads` | Planned B | Backed by patch 0005 download manager |
| `chrome.bookmarks` | Planned B | BeeRoom bookmark store |
| `chrome.history` | Planned B | Permission-gated; private history never exposed |
| `chrome.notifications` | Planned B | Mapped to Android notifications |
| `chrome.contextMenus` | Planned B | Long-press menu integration |
| `chrome.alarms` | Planned B | Android scheduling limits apply (Doze) |
| `chrome.idle`, `chrome.power` | Degraded | Coarse Android equivalents only |
| `chrome.windows` | Unsupported | Desktop window concept; single-window model |
| `chrome.debugger` | Unsupported | Use DevTools/CDP instead (DEVTOOLS.md) |
| `chrome.nativeMessaging` | Unsupported | No host-process model on Android |
| DevTools extension APIs (`chrome.devtools.*`) | Unsupported | In-app inspector is BeeRoom's own CDP client |
| `chrome.sidePanel` | Unsupported | No side-panel surface on phone UI |
| `chrome.tabGroups` | Degraded | BeeRoom has tab groups; API mapping decided in Phase B, may stay unsupported |
| `chrome.identity` (Google OAuth) | Unsupported | No Google sign-in in v1 |
| `chrome.gcm`, `chrome.instanceID` | Unsupported | Google-service dependent |
| `chrome.enterprise.*`, policy APIs | Unsupported | No managed-policy deployment |
| `chrome.tts`, `chrome.speech` | Unsupported | Not planned |
| Web Store install / auto-update | Unsupported (v1) | Unpacked (developer mode) + `.crx` sideload first; store needs Google client + signing checks |

## MV2 vs MV3 — the open decision

Whether MV2 extensions (persistent background pages, blocking
`webRequest`) run at all depends on the pinned Chromium branch:
upstream has been removing MV2. BeeRoom must either pin a branch
where the target extensions still work, or commit to MV3-only and
say so plainly. This decision is made at Phase 7 start, recorded
here, and reflected in the table above. Promising classic MV2
content-blocker compatibility on an MV3-only branch would be exactly
the kind of fake claim this document exists to prevent.

## Permission honesty

- Manifest permissions are risk-scored before install
  (rust-core `extensions` module); High/Critical always prompts with
  a plain-language explanation of what the permission allows.
- Host permissions are per-site revocable after install; "on click"
  access is offered where the API supports it.
- Extensions do not run in private tabs unless the user opts that
  extension in, per extension.
- An API marked Unsupported above throws/fails visibly. Extensions
  that feature-detect (`if (chrome.windows)`) degrade gracefully;
  extensions that assume desktop APIs break loudly, not silently.

## How this table gets updated

Only from tested builds: an API moves to "Supported" when a test
extension exercising it passes on a real BeeRoom build (TESTING.md),
with the Chromium base version noted. Until Phase 7, every row stays
exactly as planned/unsupported above.
