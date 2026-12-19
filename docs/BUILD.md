# Build
Rust core: `cargo test --manifest-path rust-core/Cargo.toml`
Full APK: needs Linux VPS (min 8 cores / 32 GB RAM / 200 GB SSD; comfortable 16-32 cores / 64 GB / 400 GB NVMe). Steps: scripts/setup-vps.sh, scripts/install-dependencies.sh, scripts/build-chromium.sh, scripts/build-rust.sh, scripts/build-android.sh, scripts/package-apk.sh. See docs/VPS-BUILD.md. Chromium compile on small machines is not supported and will fail honestly.
