#!/bin/bash
# Screenshot checks: photographs Herbarium's screens at text size 1, 2 and 3, ordinary and Caretaken, day and night,
# then tests/screens/Screens.java looks for text cut off at the edge or controls on top of each other, and compares
# against tests/golden/ when a golden exists.
#
#   tests/screens/run.sh <adb serial>        (run by ./build.sh --screens; the serial is required, never a guess)
#
# Use the emulator or your own phone, never the phone of the person who is looked after.
# Settings this changes (text size, Caretaken, day/night) are put back at the end, even on failure.
set -u
cd "$(dirname "$0")/../.."
SERIAL=${1:?usage: tests/screens/run.sh <adb serial>   (adb devices lists them)}
A="adb -s $SERIAL"
PKG=com.herbarium.home
OUT=${SCREENS_OUT:-build/screens}; rm -rf "$OUT"; mkdir -p "$OUT/dumps"
# a smaller matrix when asked (tests/screens/devices.sh runs many screen shapes): SCREENS_LOOKS, SCREENS_MODES, SCREENS_SCALES
LOOKS=${SCREENS_LOOKS:-"day night"}; MODES=${SCREENS_MODES:-"false true"}; SCALES=${SCREENS_SCALES:-"1.0 2.0 3.0"}
pair() { $A shell am broadcast -n $PKG/.Pair "$@" >/dev/null; }

# What to put back afterwards. Herbarium's settings can't be read over adb (release builds aren't debuggable), so on
# the emulator the defaults go back; on a real phone say what it had: SCREENS_RESTORE="<scale> <caretaken> <look>",
# e.g. SCREENS_RESTORE="2.0 false auto". Without it a real phone is refused rather than left at the wrong size.
case "$SERIAL" in
  emulator-*) read -r OLD_SCALE OLD_CARE OLD_LOOK <<< "${SCREENS_RESTORE:-1.0 false auto}" ;;
  *) [ -n "${SCREENS_RESTORE:-}" ] || { echo "on a real phone, set SCREENS_RESTORE=\"<scale> <caretaken> <look>\" to what it has now"; exit 2; }
     read -r OLD_SCALE OLD_CARE OLD_LOOK <<< "$SCREENS_RESTORE" ;;
esac
[ -n "${SCREENS_NO_INSTALL:-}" ] || $A install -r -g Herbarium.apk >/dev/null || { echo "install failed"; exit 1; }
restore() { pair --ef scale "$OLD_SCALE"; pair --ez caretaken "$OLD_CARE"; pair --es look "$OLD_LOOK"; $A shell input keyevent KEYCODE_HOME; }
trap restore EXIT

# fixed sample data so two runs give the same picture
SAMPLE=$($A shell "content query --uri content://sms/inbox --projection body --where \"body like 'Screens sample%'\"" 2>/dev/null | grep -c Row)
if [ "${SAMPLE:-0}" -eq 0 ]; then
  pair --es smsIn "'2255550100|Screens sample: Are we still on for lunch on Friday? I can pick you up at noon.'"
  pair --es smsIn "'2255550111|Screens sample: The pharmacy called, your prescription is ready.'"
fi

shot() {   # shot <name>
  sleep 1.6
  $A exec-out screencap -p > "$OUT/$NAME-$1.png"
  $A shell uiautomator dump /sdcard/screens-ui.xml >/dev/null 2>&1 && $A pull /sdcard/screens-ui.xml "$OUT/dumps/$NAME-$1.xml" >/dev/null 2>&1
  $A shell rm -f /sdcard/screens-ui.xml
}
open() { $A shell am start -W "$@" >/dev/null 2>&1; }

for look in $LOOKS; do
  for care in $MODES; do
    for scale in $SCALES; do
      mode=$([ $care = true ] && echo caretaken || echo ordinary)
      NAME="$look-$mode-${scale%.0}"
      pair --es look $look; pair --ez caretaken $care; pair --ef scale $scale
      $A shell am force-stop $PKG
      open -n $PKG/.HomeActivity;                         shot home
      open -n $PKG/.MessagesActivity;                     shot messages
      open -a android.intent.action.SENDTO -d sms:2255550100 -n $PKG/.ThreadActivity; shot conversation
      $A shell input keyevent KEYCODE_BACK
      open -n $PKG/.DialActivity;                         shot dialpad
      open -n $PKG/.LockActivity --ez preview true;       shot lockface
      pair --es open settings;                            shot settings
      pair --es open "settings:Calls";                    shot settings-calls
      pair --es open "settings:People";                   shot settings-people
      pair --es open "'settings:Home and look'";          shot settings-look
      pair --es open "'settings:Home and look|Other'";    shot settings-arrange
      pair --es open "settings:Caretaken";                shot settings-caretaken
      pair --es open "'settings:The computer'";           shot settings-computer
      pair --es open acta;                                shot acta
      pair --es open encyclopedia;                        shot encyclopedia
      pair --es open checkin;                             shot checkin
      open -n $PKG/.SetupActivity --ez list true;         shot setup
      $A shell input keyevent KEYCODE_HOME
    done
  done
done
trap - EXIT; restore
echo "screens: $(ls "$OUT"/*.png | wc -l) screenshots in $OUT"

mkdir -p build/screens-check && javac -nowarn -d build/screens-check tests/screens/Screens.java && java -cp build/screens-check Screens "$OUT" "${SCREENS_GOLDEN:-tests/golden}"
