#!/usr/bin/env bash
# Regenerates the website's tri-fold marketing brochure:
#   tools/brochure/brochure.html -> src/main/resources/static/digital-jukebox.pdf
# Run it after editing brochure.html, from any directory (Git Bash on Windows):
#   bash tools/brochure/generate.sh
#
# The PDF is printed by headless Google Chrome (or Microsoft Edge if Chrome is not installed).
# Set BROWSER to a browser executable to use another Chromium-based browser.
#
# Printing: US Letter, landscape, double-sided, flip on the SHORT edge, color, "actual size"
# (no fit-to-page scaling). Fold the left panel of page 1 in first, then the front cover over it.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT="$ROOT/src/main/resources/static/digital-jukebox.pdf"

if [ -z "${BROWSER:-}" ]; then
  for candidate in \
      "/c/Program Files/Google/Chrome/Application/chrome.exe" \
      "/c/Program Files (x86)/Google/Chrome/Application/chrome.exe" \
      "/c/Program Files (x86)/Microsoft/Edge/Application/msedge.exe" \
      "$(command -v google-chrome || true)" \
      "$(command -v chromium || true)"; do
    if [ -n "$candidate" ] && [ -x "$candidate" ]; then
      BROWSER="$candidate"
      break
    fi
  done
fi
if [ -z "${BROWSER:-}" ]; then
  echo "No Chrome or Edge found; set BROWSER to a Chromium-based browser executable." >&2
  exit 1
fi

# Chrome on Windows needs Windows-style paths; cygpath exists in Git Bash.
if command -v cygpath > /dev/null; then
  SRC_URL="file:///$(cygpath -m "$HERE/brochure.html")"
  OUT_ARG="$(cygpath -w "$OUT")"
else
  SRC_URL="file://$HERE/brochure.html"
  OUT_ARG="$OUT"
fi

"$BROWSER" --headless=new --disable-gpu --no-pdf-header-footer --allow-file-access-from-files \
  --print-to-pdf="$OUT_ARG" "$SRC_URL"
echo "Wrote src/main/resources/static/digital-jukebox.pdf"
