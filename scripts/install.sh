#!/usr/bin/env bash
# Build the release APK, install it on the TV and open it.
# Usage: scripts/install.sh              build + install + open
#        scripts/install.sh --set-home   also make it the default home screen
#        scripts/install.sh --stock-home switch the home screen back to Google TV
#        scripts/install.sh --enable-keys  turn on the remote-key service (hold Home = navbar, Settings key = settings)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ADB="${ADB:-$(command -v adb || echo "$HOME/Library/Android/sdk/platform-tools/adb")}"
export ANDROID_SERIAL="${ANDROID_SERIAL:-${TV_SERIAL:-mitv.home:5555}}"
export JAVA_HOME="${JAVA_HOME:-$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
OURS=com.cleanlauncher.tv/.MainActivity
# Google TV's launcher declares a higher HOME priority than any third-party launcher, and Android never applies
# a default-home choice over a higher-priority candidate. Android 14 also blocks adb from disabling just its
# HomeActivity, so the whole package has to be disabled (per user, reversible with --stock-home).
# The Google TV setup app's RecoveryActivity is the next-highest HOME candidate. If it ends up as home it shows a
# grey screen that never finishes, so boot never completes and Wi-Fi never connects (seen on a Xiaomi Google TV).
# It must be disabled FIRST, and the result verified before anything is left in place.
#
# Recovery if the TV ever hangs on a grey/black screen: Source menu -> Channels & Inputs -> Back -> Settings ->
# Apps -> See all apps -> Show system apps -> "Google TV" -> Enable.
STOCK_PKG=com.google.android.apps.tv.launcherx
SETUP_PKG=com.google.android.tungsten.setupwraith
STOCK=$STOCK_PKG/.home.HomeActivity

stock_home() {
  "$ADB" shell pm enable --user 0 "$SETUP_PKG" >/dev/null
  "$ADB" shell pm enable --user 0 "$STOCK_PKG" >/dev/null
  "$ADB" shell cmd package set-home-activity "$STOCK" >/dev/null
  "$ADB" shell input keyevent KEYCODE_HOME
}

KEYS_SERVICE=com.cleanlauncher.tv/com.cleanlauncher.tv.input.RemoteKeyService
if [[ "${1:-}" == "--enable-keys" ]]; then
  # Keep any other accessibility services that are already on.
  current=$("$ADB" shell settings get secure enabled_accessibility_services | tr -d '\r')
  if [[ "$current" == "null" || -z "$current" ]]; then services=$KEYS_SERVICE
  elif [[ ":$current:" == *":$KEYS_SERVICE:"* ]]; then services=$current
  else services="$current:$KEYS_SERVICE"; fi
  "$ADB" shell settings put secure enabled_accessibility_services "$services"
  "$ADB" shell settings put secure accessibility_enabled 1
  echo "Remote keys enabled. Turn off in Settings > Accessibility, or: adb shell settings delete secure enabled_accessibility_services"
  exit 0
fi

if [[ "${1:-}" == "--stock-home" ]]; then
  stock_home
  echo "Home screen restored to Google TV."
  exit 0
fi

"$ROOT/scripts/backgrounds.sh"
"$ROOT/gradlew" -p "$ROOT" :app:assembleRelease --console=plain -q
"$ADB" install -r "$ROOT/app/build/outputs/apk/release/app-release.apk"
if [[ "${1:-}" == "--set-home" ]]; then
  "$ADB" shell pm disable-user --user 0 "$SETUP_PKG"
  "$ADB" shell pm disable-user --user 0 "$STOCK_PKG"
  "$ADB" shell cmd package set-home-activity "$OURS"
  resolved=$("$ADB" shell cmd package resolve-activity --brief -a android.intent.action.MAIN \
    -c android.intent.category.HOME | tail -1 | tr -d '\r')
  if [[ "$resolved" != "$OURS" ]]; then
    echo "Home resolves to '$resolved', not $OURS. Rolling back." >&2
    stock_home
    exit 1
  fi
  "$ADB" shell input keyevent KEYCODE_HOME
  echo "Clean Launcher is the home screen. Undo with: scripts/install.sh --stock-home"
else
  "$ADB" shell am start -n "$OURS"
fi
