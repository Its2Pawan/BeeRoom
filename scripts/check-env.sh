#!/usr/bin/env bash
# check-env.sh — can this machine build BeeRoom? Honest verdict.
#
# Reports RAM / disk / cores against the Chromium-build requirements
# (docs/ARCHITECTURE.md section 7, docs/VPS-BUILD.md) and what this
# machine CAN do: full Chromium build, Rust core + UI prototyping
# only, or not even that. Read-only: installs nothing, deletes nothing.
#
# Usage: scripts/check-env.sh [--help]
# Exit:  0 = full build capable, 1 = below Chromium minimum,
#        2 = below even Rust-core comfort. The verdict text is the
#        point; the exit code lets CI/setup scripts branch on it.
set -euo pipefail

case "${1:-}" in
  -h|--help)
    sed -n '2,13p' "$0" | sed 's/^# \{0,1\}//'
    exit 0 ;;
  "") ;;
  *) echo "Unknown option: $1 (try --help)" >&2; exit 64 ;;
esac

cd "$(dirname "$0")/.."

# --- measure -------------------------------------------------------------
RAM_GB=$(awk '/MemTotal/{printf "%d", $2/1024/1024}' /proc/meminfo 2>/dev/null || echo 0)
SWAP_GB=$(awk '/SwapTotal/{printf "%d", $2/1024/1024}' /proc/meminfo 2>/dev/null || echo 0)
CORES=$(nproc 2>/dev/null || echo 1)
DISK_GB=$(df -BG --output=avail . 2>/dev/null | tail -1 | tr -dc '0-9')
DISK_GB=${DISK_GB:-0}
ARCH=$(uname -m)

# Memory-aware parallelism, same formula as build-chromium.sh:
# roughly 2 GB RAM per parallel link-heavy job, capped by cores.
JOBS=$(( RAM_GB / 2 ))
[ "$JOBS" -gt "$CORES" ] && JOBS=$CORES
[ "$JOBS" -lt 1 ] && JOBS=1

# --- requirements ----------------------------------------------------------
# Chromium Android release build (arm64): minimum vs comfortable.
REQ_CORES=8;   GOOD_CORES=16
REQ_RAM=32;    GOOD_RAM=64
REQ_DISK=200;  GOOD_DISK=400

verdict() { # value min good label unit
  if   [ "$1" -ge "$3" ]; then echo "OK (comfortable)"
  elif [ "$1" -ge "$2" ]; then echo "OK (minimum)"
  else echo "BELOW MINIMUM"; fi
}

echo "BeeRoom build environment check"
echo "==============================="
printf 'CPU cores : %s  (min %s, comfortable %s+)  -> %s\n' \
  "$CORES" "$REQ_CORES" "$GOOD_CORES" "$(verdict "$CORES" "$REQ_CORES" "$GOOD_CORES")"
printf 'RAM       : %s GB + %s GB swap  (min %s GB, comfortable %s GB)  -> %s\n' \
  "$RAM_GB" "$SWAP_GB" "$REQ_RAM" "$GOOD_RAM" "$(verdict "$RAM_GB" "$REQ_RAM" "$GOOD_RAM")"
printf 'Free disk : %s GB here  (min %s GB, comfortable %s GB)  -> %s\n' \
  "$DISK_GB" "$REQ_DISK" "$GOOD_DISK" "$(verdict "$DISK_GB" "$REQ_DISK" "$GOOD_DISK")"
echo "Arch      : $ARCH"
echo "Memory-aware ninja parallelism on this machine: -j$JOBS"
echo

# Toolchain presence (informational; setup-vps.sh installs these).
for tool in git python3 java cargo; do
  if command -v "$tool" >/dev/null 2>&1; then
    echo "  [present] $tool"
  else
    echo "  [missing] $tool  (scripts/setup-vps.sh installs the toolchain)"
  fi
done
if [ -d "$HOME/depot_tools" ]; then
  echo "  [present] depot_tools ($HOME/depot_tools)"
else
  echo "  [missing] depot_tools (Chromium fetch/build tools)"
fi
echo

# --- honest verdict ---------------------------------------------------------
if [ "$CORES" -ge "$REQ_CORES" ] && [ "$RAM_GB" -ge "$REQ_RAM" ] && [ "$DISK_GB" -ge "$REQ_DISK" ]; then
  echo "VERDICT: This machine can build Chromium for BeeRoom."
  echo "  First build: hours (fetch ~35 GB + compile). Incremental: minutes."
  echo "  Next: scripts/setup-vps.sh && scripts/build-chromium.sh"
  exit 0
elif [ "$RAM_GB" -ge 4 ] && [ "$DISK_GB" -ge 10 ]; then
  echo "VERDICT: This machine CANNOT compile Chromium (below minimum above)."
  echo "  The final chrome link step will OOM or the checkout will not fit."
  echo "  It CAN build/test the Rust core and prototype UI:"
  echo "    cargo test && cargo run -p beeroom-core -- demo"
  echo "  For a real APK you need a VPS: 8+ cores, 32+ GB RAM, 200+ GB SSD"
  echo "  (comfortable: 16-32 cores, 64 GB RAM, 400 GB NVMe). See docs/VPS-BUILD.md."
  exit 1
else
  echo "VERDICT: This machine is below even Rust-core comfort (RAM/disk)."
  echo "  Docs and patch plans can be read/edited; builds will struggle."
  echo "  Minimum useful dev box: 4 GB RAM, 10 GB free disk."
  echo "  Chromium build VPS: 8+ cores, 32+ GB RAM, 200+ GB SSD (docs/VPS-BUILD.md)."
  exit 2
fi
