# Extension compatibility (honest status)

Runtime: Chromium C++ extension system re-enabled by fork patches
(Kiwi-style). Policy (manifest, permission risk, enable state):
Rust `extensions` module. Nothing here is implemented until Phase 7;
this file is the contract for what will be claimed.

| API | Planned | Notes |
|---|---|---|
| chrome.storage | Phase A | local + sync-as-local |
| chrome.runtime | Phase A | messaging, onInstalled |
| chrome.cookies | Phase A | |
| chrome.webRequest | Phase A | blocking subset; MV3 declarativeNetRequest preferred |
| chrome.scripting | Phase A | content scripts |
| chrome.tabs | Phase B | mapped to Android tab model; no windows |
| chrome.downloads | Phase B | via download manager |
| chrome.bookmarks | Phase B | |
| chrome.notifications | Phase B | Android notifications |
| chrome.contextMenus | Phase B | long-press menu |
| chrome.windows | Unsupported | desktop concept |
| chrome.debugger | Unsupported | use DevTools CDP instead |
| nativeMessaging | Unsupported | no host process model on Android |
| devtools extensions | Unsupported | |

Install sources: unpacked (developer mode) and `.crx` sideload first.
Chrome Web Store: not promised (store client + signing checks).

Permissions: never silently granted. Rust risk scoring gates install:
High/Critical (e.g. `<all_urls>`, webRequestBlocking, debugger) always
prompts with plain-language explanation.
