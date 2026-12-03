#!/bin/bash
# Publish a new Herbarium for Android in one go:
#   1. makes sure the public repository exists (stebenval0/herbarium-android) and pushes the source + install guide (README.md)
#   2. builds the next version (./release.sh), signed with ~/.config/herbarium/android-signing.jks
#   3. publishes it as a GitHub release: Herbarium-<version>.apk, latest.json (for in-app updates),
#      and Herbarium.apk, so https://github.com/$REPO/releases/latest/download/Herbarium.apk is always the newest
# Usage: ./publish.sh "What's new, in one sentence" [version, e.g. 0.2.3.8]
set -e
cd "$(dirname "$0")"
REPO=stebenval0/herbarium-android
GH=$(command -v gh || echo "$HOME/.local/bin/gh")
[[ -x $GH ]] || { echo "gh isn't installed: sudo pacman -S github-cli, then gh auth login"; exit 1; }
"$GH" auth status >/dev/null 2>&1 || { echo "gh isn't logged in: run gh auth login"; exit 1; }
[[ -f $HOME/.config/herbarium/android-signing.jks ]] || { echo "The signing key is missing (~/.config/herbarium/android-signing.jks). Restore it from your backup: without it, phones can't take updates."; exit 1; }

if ! "$GH" repo view "$REPO" >/dev/null 2>&1; then
  "$GH" repo create "$REPO" --public --description "Herbarium for Android: a calm home screen. Download it from Releases."
fi

[[ $(git branch --show-current) == main ]] || { echo "Publish from main (git checkout main, then merge the work in first)."; exit 1; }
./release.sh "${1:-}" "${2:-}"
read -r CODE NAME < VERSION
# the source and the install guide (README.md) go up with every release
git add -A && git commit -q -m "Herbarium $NAME${1:+: $1}" || true
git push -q origin main
cp "dist/Herbarium-$NAME.apk" dist/Herbarium.apk
# --latest: v0.2.x tags sort below the old v2.x ones, so "latest" must be said, or phones never see the update
"$GH" release create "v$NAME" --repo "$REPO" --title "Herbarium $NAME" --notes "${1:-Herbarium $NAME}" --latest \
  "dist/Herbarium-$NAME.apk" dist/Herbarium.apk dist/latest.json
got=$(curl -sL "https://github.com/$REPO/releases/latest/download/latest.json" | python3 -c 'import json,sys; print(json.load(sys.stdin)["code"])' 2>/dev/null || echo "?")
[[ $got == "$CODE" ]] && echo "The update link serves build $CODE." || echo "WARNING: the update link serves build $got, not $CODE. Mark v$NAME as the latest release on GitHub."
echo
echo "Published Herbarium $NAME."
echo "Download link to share:  https://github.com/$REPO/releases/latest/download/Herbarium.apk"
echo "Install guide:           https://github.com/$REPO#readme"
echo "Phones with Herbarium offer the update within a day (to see it at once: Settings → Herbarium → Check for an update)."
