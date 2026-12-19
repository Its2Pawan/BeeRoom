#!/usr/bin/env bash
# build-rust.sh — test the Rust core, then cross-build it for Android.
#
# Always runs `cargo test --workspace` first: the core must pass on
# desktop before any cross-compile. With ANDROID_NDK_HOME set (use the
# NDK inside the Chromium tree so versions match), builds
# libbeeroom_core.so for arm64-v8a via cargo-ndk into the app's
# jniLibs. Without an NDK it says so and exits 0 after tests — a
# desktop-only check is a valid, honest result, not a fake build.
#
# Memory-aware: cargo parallelism capped by RAM (~2 GB/job) and cores.
# Usage: scripts/build-rust.sh [--dry-run] [--help]
# Env: ANDROID_NDK_HOME, BEEROOM_JOBS (override parallelism).
set -euo pipefail
cd "$(dirname "$0")/.."
export PATH="$HOME/.cargo/bin:$PATH"

DRY_RUN=0
for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY_RUN=1 ;;
    -h|--help) sed -n '2,14p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "Unknown option: $arg (try --help)" >&2; exit 64 ;;
  esac
done

RAM_GB=$(awk '/MemTotal/{printf "%d", $2/1024/1024}' /proc/meminfo 2>/dev/null || echo 0)
CORES=$(nproc 2>/dev/null || echo 1)
JOBS=$(( RAM_GB / 2 ))
[ "$JOBS" -gt "$CORES" ] && JOBS=$CORES
[ "$JOBS" -lt 1 ] && JOBS=1
JOBS="${BEEROOM_JOBS:-$JOBS}"
echo "Machine: ${CORES} cores, ${RAM_GB} GB RAM -> cargo -j${JOBS}"

if [ "$DRY_RUN" -eq 1 ]; then
  echo "[dry-run] Would run: cargo test --workspace -j$JOBS"
  if [ -n "${ANDROID_NDK_HOME:-}" ]; then
    echo "[dry-run] Would run: cargo ndk -t arm64-v8a -o android/app/src/main/jniLibs build --release -p beeroom-core"
  else
    echo "[dry-run] ANDROID_NDK_HOME unset: would stop after desktop tests."
  fi
  exit 0
fi

command -v cargo >/dev/null 2>&1 || {
  echo "cargo not found. Run scripts/install-dependencies.sh." >&2; exit 1; }

cargo test --workspace -j"$JOBS"

if [ -z "${ANDROID_NDK_HOME:-}" ]; then
  echo "ANDROID_NDK_HOME not set. Chromium tree provides one under"
  echo "third_party/android_toolchain/ndk, or install NDK r26+ via SDK manager."
  echo "Desktop tests passed; skipping Android cross-build (no .so produced)."
  exit 0
fi

cargo ndk -t arm64-v8a -o android/app/src/main/jniLibs \
  build --release -p beeroom-core -j"$JOBS"
echo "libbeeroom_core.so -> android/app/src/main/jniLibs/arm64-v8a/"
