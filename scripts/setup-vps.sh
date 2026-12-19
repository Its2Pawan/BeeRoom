#!/usr/bin/env bash
# setup-vps.sh — prepare a VPS to build BeeRoom.
#
# Runs scripts/check-env.sh first (honest machine verdict), then
# scripts/install-dependencies.sh (toolchain). A small VPS still gets
# the toolchain for Rust-core/UI work, but this script says plainly
# that it cannot compile Chromium — it never pretends otherwise.
#
# Usage: scripts/setup-vps.sh [--dry-run] [--help]
#   --dry-run  print what would happen, install nothing.
set -euo pipefail
cd "$(dirname "$0")/.."

DRY_RUN=0
for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY_RUN=1 ;;
    -h|--help) sed -n '2,11p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "Unknown option: $arg (try --help)" >&2; exit 64 ;;
  esac
done

echo "== Machine check =="
# check-env exits non-zero below Chromium minimum; that is information,
# not a setup failure — capture it and continue with eyes open.
ENV_RC=0
./scripts/check-env.sh || ENV_RC=$?
echo

if [ "$DRY_RUN" -eq 1 ]; then
  echo "[dry-run] Would run: scripts/install-dependencies.sh"
  echo "[dry-run] Nothing installed."
  exit 0
fi

echo "== Toolchain install =="
./scripts/install-dependencies.sh

echo
if [ "$ENV_RC" -eq 0 ]; then
  echo "Setup done. This machine meets Chromium minimums."
  echo "Next: export PATH=\$HOME/depot_tools:\$HOME/.cargo/bin:\$PATH"
  echo "      scripts/build-chromium.sh   # first run: hours, ~35 GB fetch"
else
  echo "Setup done, BUT this machine is below Chromium build minimums"
  echo "(see verdict above). Rust core + UI prototyping will work:"
  echo "  cargo test && scripts/build-rust.sh"
  echo "Chromium compile needs a bigger VPS: docs/VPS-BUILD.md."
fi
