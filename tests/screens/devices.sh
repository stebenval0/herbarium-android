#!/bin/bash
# Herbarium on many kinds of phone, on the emulator: the same screens photographed and checked at several screen
# shapes and densities (small and old, ordinary, tall and dense, a 4:3 e-paper tablet, a big tablet, an unfolded
# foldable) and with Android's own font size turned up. Each shape's pictures go to screens-devices/<shape>/ (outside build/, which every build wipes).
#
#   tests/screens/devices.sh emulator-5554 [shape…]      (emulator only: it changes the screen size and font size)
set -u
cd "$(dirname "$0")/../.."
SERIAL=${1:?usage: tests/screens/devices.sh <emulator serial> [shape…]}; shift
case "$SERIAL" in emulator-*) ;; *) echo "emulator only (this changes the screen size)"; exit 2 ;; esac
A="adb -s $SERIAL"
# name  size  density  android-font-scale
ALL="small:480x854:240:1.0 compact:720x1280:320:1.0 tall:1440x3200:560:1.0 epaper:1404x1872:300:1.0 tablet:1600x2560:320:1.0 foldable:1768x2208:420:1.0 bigfont:720x1600:280:1.3"
WANT=${*:-}
back() { $A shell wm size reset; $A shell wm density reset; $A shell settings put system font_scale 1.0; }
trap back EXIT
$A install -r -g Herbarium.apk >/dev/null || { echo "install failed"; exit 1; }
fails=0
for spec in $ALL; do
  IFS=: read -r name size dens font <<< "$spec"
  [ -z "$WANT" ] || [[ " $WANT " == *" $name "* ]] || continue
  echo "== $name ($size, ${dens}dpi, font ${font})"
  $A shell wm size "$size"; $A shell wm density "$dens"; $A shell settings put system font_scale "$font"
  sleep 3
  SCREENS_NO_INSTALL=1 SCREENS_OUT="screens-devices/$name" SCREENS_GOLDEN=/nonexistent SCREENS_LOOKS="${SCREENS_LOOKS:-day}" \
    SCREENS_SCALES="${SCREENS_SCALES:-1.0 3.0}" tests/screens/run.sh "$SERIAL" 2>&1 | grep -v '^no golden' | tail -25 || fails=$((fails + 1))
done
exit $fails
