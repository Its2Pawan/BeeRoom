# Troubleshooting

## Chromium build OOM-killed at link step
The final `chrome` link is the RAM peak. Lower parallelism
(`autoninja -j4`), keep `use_thin_lto = false`, `symbol_level = 0`,
add swap (32 GB swapfile helps, slowly). Real fix: more RAM.

## `fetch android` takes forever / disk full
Chromium checkout is ~35 GB, `out/` another 60–120 GB per config.
Check `df -h` before starting; 200 GB free minimum.

## Gradle: SDK location not found
Export `ANDROID_HOME` (and accept licences:
`$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --licenses`).

## cargo-ndk: NDK not found
Set `ANDROID_NDK_HOME` to the NDK inside the Chromium tree
(`third_party/android_toolchain/ndk`) so versions match.

## APK installs but shows "engine not linked"
Expected in scaffold builds: the Chromium engine libs are not in
`jniLibs` yet. That placeholder is intentional — BeeRoom never falls
back to WebView silently.

## Extensions don't load
Extension runtime needs the fork patches (ARCHITECTURE.md §3).
Unpacked developer-mode loading comes first; Chrome Web Store install
is not promised. Check `docs/EXTENSIONS.md` for supported APIs.

## Proxy set but IP unchanged
Proxy must go through Chromium's ProxyConfigService bridge patch.
Command-line `--proxy-server` only applies at process start.
Verify with the in-app proxy test (latency) and a what-is-my-IP page;
never trust a UI label alone.

## DevTools not reachable
By design it binds localhost only. Use `adb forward tcp:9222
localabstract:chrome_devtools_remote` then `chrome://inspect`.
Never bind 0.0.0.0.
