#!/usr/bin/env bash
# build-android.sh — Gradle build of the BeeRoom Android app.
#
# Requires JDK 17 + Android SDK (ANDROID_HOME or ANDROID_SDK_ROOT).
# For a browsing APK, the Chromium engine libs (build-chromium.sh)
# and libbeeroom_core.so (build-rust.sh) must already be in jniLibs;
# without them the scaffold APK builds but shows "engine not linked"
# by design — BeeRoom never silently falls back to WebView.
#
# Memory-aware: Gradle workers capped by RAM (~2 GB/worker) and cores,
# heap sized to leave headroom on small VPS machines.
# Usage: scripts/build-android.sh [--dry-run] [--debug-only] [--help]
# Env: ANDROID_HOME / ANDROID_SDK_ROOT, BEEROOM_JOBS.
set -euo pipefail
cd "$(dirname "$0")/.."

DRY_RUN=0; DEBUG_ONLY=0
for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY_RUN=1 ;;
    --debug-only) DEBUG_ONLY=1 ;;
    -h|--help) sed -n '2,13p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "Unknown option: $arg (try --help)" >&2; exit 64 ;;
  esac
done

RAM_GB=$(awk '/MemTotal/{printf "%d", $2/1024/1024}' /proc/meminfo 2>/dev/null || echo 0)
CORES=$(nproc 2>/dev/null || echo 1)
JOBS=$(( RAM_GB / 2 ))
[ "$JOBS" -gt "$CORES" ] && JOBS=$CORES
[ "$JOBS" -lt 1 ] && JOBS=1
JOBS="${BEEROOM_JOBS:-$JOBS}"
# Gradle heap: quarter of RAM, clamped 1-4 GB.
HEAP_GB=$(( RAM_GB / 4 ))
[ "$HEAP_GB" -gt 4 ] && HEAP_GB=4
[ "$HEAP_GB" -lt 1 ] && HEAP_GB=1
echo "Machine: ${CORES} cores, ${RAM_GB} GB RAM -> gradle workers=$JOBS heap=${HEAP_GB}g"

TASKS="assembleDebug"
[ "$DEBUG_ONLY" -eq 0 ] && TASKS="assembleDebug assembleRelease"

if [ "$DRY_RUN" -eq 1 ]; then
  echo "[dry-run] Would run in android/: ./gradlew $TASKS"
  echo "[dry-run]   --max-workers=$JOBS -Dorg.gradle.jvmargs=-Xmx${HEAP_GB}g"
  if [ -z "${ANDROID_HOME:-}" ] && [ -z "${ANDROID_SDK_ROOT:-}" ]; then
    echo "[dry-run] NOTE: ANDROID_HOME unset; real run would fail here."
  fi
  exit 0
fi

if [ -z "${ANDROID_HOME:-}" ] && [ -z "${ANDROID_SDK_ROOT:-}" ]; then
  echo "ANDROID_HOME not set; cannot run Gradle Android build here." >&2
  echo "On the VPS: export ANDROID_HOME=\$HOME/Android/Sdk" >&2
  echo "(accept licences: \$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --licenses)" >&2
  exit 1
fi

cd android
# shellcheck disable=SC2086
./gradlew $TASKS --max-workers="$JOBS" \
  -Dorg.gradle.jvmargs="-Xmx${HEAP_GB}g"
echo "APKs under android/app/build/outputs/apk/"
