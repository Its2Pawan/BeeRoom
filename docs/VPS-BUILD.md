# BeeRoom — VPS build guide

## Machine

Minimum realistic: 8 cores, 32 GB RAM, 200 GB SSD. Comfortable:
16–32 cores, 64 GB RAM, 400 GB NVMe. See ARCHITECTURE.md §7.
A small VPS (≤8 GB RAM) can build the Rust core and prototype UI,
but cannot link Chromium.

## Steps

```sh
git clone <beeroom-repo> && cd beeroom-browser
scripts/setup-vps.sh
export PATH=$HOME/depot_tools:$HOME/.cargo/bin:$PATH

# 1. Chromium fork (first run: fetch ~35 GB, build hours)
CHROMIUM_BRANCH=refs/branch-heads/<stable> scripts/build-chromium.sh

# 2. Rust core for arm64
export ANDROID_NDK_HOME=$HOME/chromium/src/third_party/android_toolchain/ndk
scripts/build-rust.sh

# 3. Android app
export ANDROID_HOME=$HOME/Android/Sdk
scripts/build-android.sh

# 4. Collect + checksum
scripts/package-apk.sh
```

## Signing (release)

Create a keystore once, keep it off-repo, reference via
`android/keystore.properties` (gitignored):

```sh
keytool -genkeypair -v -keystore beeroom-release.jks \
  -alias beeroom -keyalg RSA -keysize 4096 -validity 10000
```

Never commit the keystore or passwords. Losing it means users cannot
update in place.

## Build targets

- `arm64-v8a`: primary.
- `armeabi-v7a`: only if the chosen Chromium branch still supports it;
  check `target_cpu = "arm"` in args.gn and expect a second full build.
- Smoke test target: `content_shell_apk` (proves toolchain, not a product).

## Caching

ccache is enabled in args.gn. Keep `out/` between builds; incremental
builds are minutes, clean builds are hours. Do not re-fetch Chromium
per build — `gclient sync` only on branch bumps.
