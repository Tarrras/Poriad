#!/bin/sh
# ./render.sh <сторінка без .html> <назва>: ../<назва>.jpg, 1440×1800 через Chrome
cd "$(dirname "$0")" && T=$(mktemp -d) && "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" --headless=new --disable-gpu --hide-scrollbars --allow-file-access-from-files \
  --user-data-dir="$T/p" --force-device-scale-factor=1.3333334 --window-size=1080,1350 --virtual-time-budget=4000 --screenshot="$T/o.png" "file://$PWD/$1.html" 2>/dev/null \
  && sips -s format jpeg -s formatOptions 92 "$T/o.png" --out "../$2.jpg" >/dev/null
