#!/usr/bin/env bash
# install-dependencies.sh — install the BeeRoom build toolchain.
#
# Installs: system build deps + JDK 17 (apt, if available), Rust via
# rustup + aarch64-linux-android target + cargo-ndk, and Chromium's
# depot_tools into ~/depot_tools. Android SDK/NDK come from the
# Chromium tree's own scripts (third_party) so versions match the
# pinned Chromium branch — this script does not install a second SDK.
#
# Idempotent: already-installed pieces are skipped. Uses sudo for apt.
# Usage: scripts/install-dependencies.sh [--dry-run] [--help]
#   --dry-run  print commands that would run, change nothing.
set -euo pipefail

DRY_RUN=0
for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY_RUN=1 ;;
    -h|--help) sed -n '2,13p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "Unknown option: $arg (try --help)" >&2; exit 64 ;;
  esac
done

run() {
  if [ "$DRY_RUN" -eq 1 ]; then
    echo "[dry-run] $*"
  else
    echo "+ $*"
    "$@"
  fi
}

# --- system packages -------------------------------------------------------
if command -v apt-get >/dev/null 2>&1; then
  run sudo apt-get update
  run sudo apt-get install -y --no-install-recommends \
    git curl python3 pkg-config build-essential clang lld \
    openjdk-17-jdk unzip zip ccache
else
  echo "No apt-get found. Install manually: git curl python3 clang lld"
  echo "JDK 17, unzip, zip, ccache, build-essential equivalents."
fi

# --- Rust ------------------------------------------------------------------
if command -v cargo >/dev/null 2>&1; then
  echo "Rust already present: $(cargo --version 2>/dev/null || echo unknown)"
else
  if [ "$DRY_RUN" -eq 1 ]; then
    echo "[dry-run] curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh -s -- -y"
  else
    curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh -s -- -y
    # shellcheck disable=SC1091
    [ -f "$HOME/.cargo/env" ] && source "$HOME/.cargo/env"
  fi
fi
if [ "$DRY_RUN" -eq 0 ] && command -v rustup >/dev/null 2>&1; then
  run rustup target add aarch64-linux-android
  # cargo-ndk: skip reinstall if already there (it is a slow build).
  if cargo ndk --version >/dev/null 2>&1; then
    echo "cargo-ndk already present."
  else
    run cargo install cargo-ndk --locked
  fi
elif [ "$DRY_RUN" -eq 1 ]; then
  echo "[dry-run] rustup target add aarch64-linux-android"
  echo "[dry-run] cargo install cargo-ndk --locked   (if missing)"
fi

# --- depot_tools -------------------------------------------------------------
if [ -d "$HOME/depot_tools" ]; then
  echo "depot_tools already present: $HOME/depot_tools"
else
  run git clone https://chromium.googlesource.com/chromium/tools/depot_tools.git \
    "$HOME/depot_tools"
fi

echo
echo "Add to PATH: export PATH=\$HOME/depot_tools:\$HOME/.cargo/bin:\$PATH"
if [ "$DRY_RUN" -eq 0 ]; then
  java -version 2>&1 | head -1 || echo "java: NOT FOUND (JDK 17 required)"
  cargo --version 2>/dev/null || echo "cargo: NOT FOUND"
fi
