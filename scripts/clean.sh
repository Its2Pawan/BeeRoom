#!/usr/bin/env bash
# clean.sh — remove BeeRoom build outputs (destructive; guarded).
#
# Removes: cargo target/, dist/, android build dirs, generated jniLibs
# .so files. Does NOT touch the Chromium checkout (35 GB+ of fetch;
# remove manually if truly intended), source, config, or keystores.
#
# Usage: scripts/clean.sh [--dry-run] [--yes] [--help]
#   --dry-run  list what would be deleted, delete nothing.
#   --yes      skip the confirmation prompt (for CI).
# Without --yes it asks first; without a TTY it refuses (use --yes).
set -euo pipefail
cd "$(dirname "$0")/.."

DRY_RUN=0; YES=0
for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY_RUN=1 ;;
    --yes) YES=1 ;;
    -h|--help) sed -n '2,11p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "Unknown option: $arg (try --help)" >&2; exit 64 ;;
  esac
done

TARGETS=(target dist android/app/build android/build
         android/app/src/main/jniLibs)

echo "Will remove (if present):"
for t in "${TARGETS[@]}"; do
  if [ -e "$t" ]; then
    echo "  $t ($(du -sh "$t" 2>/dev/null | cut -f1))"
  else
    echo "  $t (absent)"
  fi
done
echo "Chromium checkout is NOT touched."

if [ "$DRY_RUN" -eq 1 ]; then
  echo "[dry-run] Nothing deleted."
  exit 0
fi

if [ "$YES" -eq 0 ]; then
  if [ ! -t 0 ]; then
    echo "Refusing to delete without confirmation (no TTY). Use --yes." >&2
    exit 1
  fi
  read -r -p "Delete the above? [y/N] " reply
  case "$reply" in
    y|Y|yes|YES) ;;
    *) echo "Aborted; nothing deleted."; exit 0 ;;
  esac
fi

cargo clean 2>/dev/null || true
rm -rf dist android/app/build android/build \
       android/app/src/main/jniLibs
echo "Cleaned. Chromium checkout untouched."
