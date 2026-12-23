#!/bin/sh
# ./render.sh <сторінка без .html> <назва>: ../<назва>.jpg, 1920×1080 (Chrome у подвоєному розмірі, далі зменшення)
cd "$(dirname "$0")" && T=$(mktemp -d) && "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" --headless=new --hide-scrollbars --allow-file-access-from-files --use-angle=swiftshader --enable-unsafe-swiftshader \
  --user-data-dir="$T/p" --force-device-scale-factor=2 --window-size=1600,900 --virtual-time-budget=5000 --screenshot="$T/o.png" "file://$PWD/$1.html" 2>/dev/null \
  && sips -Z 1920 -s format jpeg -s formatOptions 93 "$T/o.png" --out "../$2.jpg" >/dev/null
