# Rust core on Android (JNI + cargo-ndk)

BeeRoom's Rust core (`rust-core/`, zero dependencies) links into the
Android app as `libbeeroom_core.so`. Kotlin calls it through
`RustBridge.nativeCommand(String): String` — string command in, JSON
out (`rust-core/src/jni.rs::handle_command`). The JNI export
`Java_com_beeroom_browser_core_RustBridge_nativeCommand` is implemented
std-only via the JNINativeInterface table; no `jni` crate needed.

Commands live today: `version`, `settings.default`, `settings.get`,
`omnibox <text>` (search/URL resolution with DuckDuckGo default).
Other bridge commands return an honest error JSON until their Rust
handlers land; the app keeps working with local storage meanwhile.

## Build the .so locally

```bash
rustup target add aarch64-linux-android
cargo install cargo-ndk
export ANDROID_NDK_HOME=$HOME/Android/Sdk/ndk/<version>
scripts/build-rust.sh   # tests, then cargo-ndk -> android/app/src/main/jniLibs/
```

## Build the .so in GitHub Actions

Workflow files can only be added by the repo owner. Add
`.github/workflows/android.yml` with the Rust step BEFORE
`gradle assembleDebug`:

```yaml
name: Android APK
on: [push, workflow_dispatch]
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '17'
      - name: Install Rust Android target + cargo-ndk
        run: |
          rustup target add aarch64-linux-android
          cargo install cargo-ndk --locked
      - name: Build Rust core .so
        env:
          ANDROID_NDK_HOME: ${{ env.ANDROID_NDK_HOME }}
        run: |
          export ANDROID_NDK_HOME=$(ls -d $ANDROID_HOME/ndk/* | sort -V | tail -1)
          cargo ndk -t arm64-v8a -o android/app/src/main/jniLibs \
            build --release -p beeroom-core --manifest-path rust-core/Cargo.toml
      - name: Build debug APK
        working-directory: android
        run: gradle assembleDebug --no-daemon
      - uses: actions/upload-artifact@v4
        with:
          name: beeroom-debug-apk
          path: android/app/build/outputs/apk/debug/*.apk
```

With the .so inside the APK, `RustBridge.isAvailable` becomes true and
omnibox/settings answers come from Rust. Without it, the app still
browses (Light/WebView mode) and stores bookmarks/history/tabs
locally — nothing is faked either way.

## Honest status

- Light mode browsing: working (WebView, downloads, desktop mode).
- Rust core logic: tested on desktop (52 tests), JNI bridge ready,
  .so needs the cargo-ndk step above to ship inside the APK.
- Chromium (full) mode: needs the Chromium fork build on a big VPS;
  until then that mode shows its not-linked message by design.
