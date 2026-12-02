#!/usr/bin/env bash
# Undo scripts/debloat.sh: reinstall removed system packages and allow background execution again.
# Usage: scripts/restore.sh            (restore everything)
#        scripts/restore.sh <pkg>...   (restore specific packages)
set -uo pipefail

ADB="${ADB:-$(command -v adb || echo "$HOME/Library/Android/sdk/platform-tools/adb")}"
export ANDROID_SERIAL="${ANDROID_SERIAL:-${TV_SERIAL:-mitv.home:5555}}"

# Pull the lists from debloat.sh so the two never drift apart.
eval "$(sed -n '/^REMOVE=(/,/^)/p;/^NO_BACKGROUND=(/,/^)/p' "$(dirname "$0")/debloat.sh")"
if (($#)); then REMOVE=("$@"); NO_BACKGROUND=("$@"); fi

"$ADB" wait-for-device
for p in "${REMOVE[@]}"; do "$ADB" shell cmd package install-existing "$p" 2>/dev/null | grep -v "^$" ; done
for p in "${NO_BACKGROUND[@]}"; do "$ADB" shell cmd appops set "$p" RUN_ANY_IN_BACKGROUND allow 2>/dev/null; done
if [[ $# -eq 0 ]]; then
  "$ADB" shell settings put secure screensaver_default_component com.google.android.apps.tv.dreamx/.service.Backdrop
  "$ADB" shell settings delete secure screensaver_components >/dev/null
fi
echo "Restored."
