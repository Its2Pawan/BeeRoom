# Tests

- Rust core unit/integration tests: `cargo test` (rust-core/tests/).
  Covers proxy parsing/redaction, tab privacy, settings validation,
  extension risk, download state machine, security helpers, JNI handler.
- Android UI/instrumented tests: Phase 4+ (needs SDK + device/emulator).
- Chromium patch tests: upstream test targets on the VPS
  (e.g. `chrome_public_test_apk`), Phase 2+.
- Manual device matrix + test report: Phase 10. Unimplemented
  features are never marked completed.
