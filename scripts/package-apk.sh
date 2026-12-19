#!/usr/bin/env bash
# package-apk.sh — collect built APKs + SHA-256 checksums into dist/.
#
# Fails loudly if no APK exists: a missing APK must never look like a
# successful release. Copies (never moves) from Gradle output, so the
# build tree stays intact. dist/ contents are replaced each run.
#
# Usage: scripts/package-apk.sh [--dry-run] [--help]
#   --dry-run  list APKs that would be packaged, copy nothing.
set -euo pipefail
cd "$(dirname "$0")/.."

DRY_RUN=0
for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY_RUN=1 ;;
    -h|--help) sed -n '2,9p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "Unknown option: $arg (try --help)" >&2; exit 64 ;;
  esac
done

shopt -s globstar nullglob
apks=(android/app/build/outputs/apk/**/*.apk)

if [ "${#apks[@]}" -eq 0 ]; then
  echo "No APKs found under android/app/build/outputs/apk/." >&2
  echo "Run scripts/build-chromium.sh, build-rust.sh, build-android.sh first." >&2
  echo "There is no BeeRoom APK until the Chromium fork builds on a VPS." >&2
  exit 1
fi

echo "Found ${#apks[@]} APK(s):"
for apk in "${apks[@]}"; do
  echo "  $apk ($(du -h "$apk" | cut -f1))"
done

if [ "$DRY_RUN" -eq 1 ]; then
  echo "[dry-run] Would copy the above into dist/ and write dist/SHA256SUMS.txt"
  exit 0
fi

mkdir -p dist
# Replace previous packaging so stale APKs never ship by accident.
rm -f dist/*.apk dist/SHA256SUMS.txt
for apk in "${apks[@]}"; do
  cp "$apk" dist/
done
(cd dist && sha256sum ./*.apk > SHA256SUMS.txt && cat SHA256SUMS.txt)
echo "Packaged into dist/ (verify with: cd dist && sha256sum -c SHA256SUMS.txt)"
