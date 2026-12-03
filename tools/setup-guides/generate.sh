#!/usr/bin/env bash
# Regenerates the website's setup guides from the repository's Markdown guides:
#   WindowsConfig.md -> src/main/resources/static/windows_setup.html
#   LinuxConfig.md   -> src/main/resources/static/linux_setup.html
# Run it after editing either guide, from any directory (Git Bash on Windows includes perl):
#   bash tools/setup-guides/generate.sh
#
# adapt.pl     replaces links to repo-only documents (README, MasterConfig, docs/*.yml) and the
#              build-from-source steps with their website equivalents;
# md2html.pl   converts the result to HTML and fills guide-template.html (navigation bar,
#              contents box, styling, footer).
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
STATIC="$ROOT/src/main/resources/static"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

generate() {
  local os=$1 md=$2 page=$3 title=$4 description=$5
  perl "$HERE/adapt.pl" "$os" "$ROOT/$md" "$WORK/$os.md"
  perl "$HERE/md2html.pl" "$WORK/$os.md" "$HERE/guide-template.html" "$STATIC/$page" \
    "$title" "$description"
  echo "Wrote src/main/resources/static/$page"
}

generate windows WindowsConfig.md windows_setup.html "Windows Setup Guide" \
  "How to set up a Windows PC as a JukeANator digital jukebox: Java, VLC or Winamp, touchscreens, kiosk mode, auto-start at power-on and network security."
generate linux LinuxConfig.md linux_setup.html "Linux Setup Guide" \
  "How to set up a Linux Mint PC as a JukeANator digital jukebox: Java, VLC, serial and USB touchscreens, kiosk mode, auto-start at power-on and network security."
