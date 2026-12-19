#!/usr/bin/env bash
# build-chromium.sh — fetch + patch + build Chromium for Android (arm64).
#
# THE LONG STEP: first run fetches ~35 GB and compiles for hours.
# Needs a real build machine: 8+ cores, 32+ GB RAM, 200+ GB SSD
# (run scripts/check-env.sh for an honest verdict on this machine).
# Memory-aware: Ninja parallelism is capped by RAM (~2 GB/job) so a
# smaller VPS swaps instead of OOM-killing the final link step.
#
# Patches apply in chromium/patches/series order. Placeholder patches
# (containing "NOT COMPILED") are SKIPPED with a warning — they are
# patch plans, not working patches, and applying stub diffs would
# only fail confusingly. Remove the marker when a patch becomes real.
#
# Usage: scripts/build-chromium.sh [--dry-run] [--help]
#   --dry-run  print the plan (machine, jobs, patches, args.gn), run nothing.
# Env: CHROMIUM_DIR (default ~/chromium), CHROMIUM_BRANCH
#      (e.g. refs/branch-heads/6613; empty = trunk — pin a stable
#      branch for real builds), BEEROOM_JOBS (override parallelism).
set -euo pipefail
cd "$(dirname "$0")/.."
REPO_DIR=$PWD
export PATH="$HOME/depot_tools:$HOME/.cargo/bin:$PATH"

DRY_RUN=0
for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY_RUN=1 ;;
    -h|--help) sed -n '2,19p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "Unknown option: $arg (try --help)" >&2; exit 64 ;;
  esac
done

CHROMIUM_DIR="${CHROMIUM_DIR:-$HOME/chromium}"
BRANCH="${CHROMIUM_BRANCH:-}"
RAM_GB=$(awk '/MemTotal/{printf "%d", $2/1024/1024}' /proc/meminfo 2>/dev/null || echo 0)
CORES=$(nproc 2>/dev/null || echo 1)
DISK_GB=$(df -BG --output=avail . 2>/dev/null | tail -1 | tr -dc '0-9'); DISK_GB=${DISK_GB:-0}

# Memory-aware jobs: ~2 GB RAM per parallel link-heavy job, cap by cores.
JOBS=$(( RAM_GB / 2 ))
[ "$JOBS" -gt "$CORES" ] && JOBS=$CORES
[ "$JOBS" -lt 2 ] && JOBS=2
JOBS="${BEEROOM_JOBS:-$JOBS}"

echo "Machine: ${CORES} cores, ${RAM_GB} GB RAM, ${DISK_GB} GB free disk -> ninja -j${JOBS}"
echo "Chromium dir: $CHROMIUM_DIR   Branch: ${BRANCH:-<trunk>}"
if [ "$RAM_GB" -lt 32 ] || [ "$DISK_GB" -lt 200 ]; then
  echo "WARNING: below Chromium minimum (32 GB RAM / 200 GB disk)."
  echo "         The link step will likely OOM or the checkout will not fit."
  echo "         Run scripts/check-env.sh. Continuing only if you insist."
fi

# Patch plan from series file (order + placeholder detection).
echo "Patch series (chromium/patches/series):"
PATCHES=()
while IFS= read -r line; do
  case "$line" in ''|'#'*) continue ;; esac
  patch="$REPO_DIR/chromium/patches/$line"
  if [ ! -f "$patch" ]; then
    echo "  [MISSING] $line"; continue
  fi
  if grep -q "NOT COMPILED" "$patch"; then
    echo "  [skip: NOT COMPILED placeholder] $line"
  else
    echo "  [apply] $line"
    PATCHES+=("$patch")
  fi
done < "$REPO_DIR/chromium/patches/series"

if [ "$DRY_RUN" -eq 1 ]; then
  echo
  echo "[dry-run] Would: fetch android into $CHROMIUM_DIR (if absent),"
  echo "[dry-run]        checkout ${BRANCH:-trunk}, gclient sync, runhooks,"
  echo "[dry-run]        apply ${#PATCHES[@]} real patch(es) listed above,"
  echo "[dry-run]        gn gen out/BeeRoom (arm64, symbol_level=0,"
  echo "[dry-run]        use_thin_lto=false, ccache), then:"
  echo "[dry-run]        autoninja -C out/BeeRoom -j$JOBS chrome_public_apk"
  echo "[dry-run] Nothing was fetched, patched, or built."
  exit 0
fi

command -v fetch >/dev/null 2>&1 || {
  echo "depot_tools not on PATH. Run scripts/setup-vps.sh first." >&2; exit 1; }

if [ ! -d "$CHROMIUM_DIR/src" ]; then
  mkdir -p "$CHROMIUM_DIR"
  (cd "$CHROMIUM_DIR" && fetch --nohooks android)
fi
cd "$CHROMIUM_DIR/src"
if [ -n "$BRANCH" ]; then
  git fetch origin "$BRANCH" && git checkout FETCH_HEAD
fi
gclient sync -D --nohooks
./build/install-build-deps-android.sh || true
gclient runhooks

for patch in "${PATCHES[@]}"; do
  echo "Applying $patch"
  git apply "$patch"
done
if [ "${#PATCHES[@]}" -eq 0 ]; then
  echo "NOTE: no real patches applied (all placeholders). This builds"
  echo "      stock Chromium chrome_public_apk — a toolchain smoke test,"
  echo "      not BeeRoom. See chromium/patches/ and docs/ROADMAP.md."
fi

mkdir -p out/BeeRoom
cat > out/BeeRoom/args.gn <<'GN'
target_os = "android"
target_cpu = "arm64"
is_debug = false
is_component_build = false
symbol_level = 0
use_remoteexec = false
ccache = "ccache"
# Small-VPS safety: thin LTO off keeps link RAM down.
use_thin_lto = false
GN

gn gen out/BeeRoom
# chrome_public_apk = full browser APK target. Content Shell smoke test:
#   autoninja -C out/BeeRoom content_shell_apk
autoninja -C out/BeeRoom -j"$JOBS" chrome_public_apk
echo "Built: $CHROMIUM_DIR/src/out/BeeRoom/apks/ChromePublic.apk"
echo "Phase 2 wires BeeRoom UI/Rust into this target (see chromium/BUILD.md)."
