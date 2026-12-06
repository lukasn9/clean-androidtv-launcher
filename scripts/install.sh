#!/usr/bin/env bash
# Build the release APK, install it on the TV and open it.
# Usage: scripts/install.sh              build + install + open
#        scripts/install.sh --set-home   also make it the default home screen
#        scripts/install.sh --stock-home switch the home screen back to Google TV
#        scripts/install.sh --enable-keys  turn on the remote-key service (hold Home = navbar, Settings key = settings, Input key = inputs)
#        scripts/install.sh --grant-settings  let launcher Settings change Android settings (screensaver, power, time...)
#        scripts/install.sh --allow-installs  let the App Store install apps ("Install unknown apps" for the launcher)
set -euo pipefail

source "$(dirname "$0")/lib.sh"
use_tv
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

if [[ "${1:-}" == "--grant-settings" ]]; then
  # One-time grant: lets launcher Settings change Android settings (screensaver, power, date & time, sounds, accessibility).
  "$ADB" shell pm grant com.cleanlauncher.tv android.permission.WRITE_SECURE_SETTINGS
  echo "Granted. Revoke with: adb shell pm revoke com.cleanlauncher.tv android.permission.WRITE_SECURE_SETTINGS"
  exit 0
fi

if [[ "${1:-}" == "--allow-installs" ]]; then
  # Same as Settings > Apps > Special app access > Install unknown apps > Clean Launcher. Each install still asks.
  "$ADB" shell appops set com.cleanlauncher.tv REQUEST_INSTALL_PACKAGES allow
  echo "Allowed. Undo with: adb shell appops set com.cleanlauncher.tv REQUEST_INSTALL_PACKAGES default"
  exit 0
fi

if [[ "${1:-}" == "--stock-home" ]]; then
  stock_home
  echo "Home screen restored to Google TV."
  exit 0
fi

"$ROOT/scripts/images.sh"
find_java
"$ROOT/gradlew" -p "$ROOT" :app:assembleRelease --console=plain -q
keys_before=$("$ADB" shell settings get secure enabled_accessibility_services | tr -d '\r')
"$ADB" install -r "$ROOT/app/build/outputs/apk/release/app-release.apk"
# Android turns an app's accessibility service off when the app is force-stopped. If the remote-key service was
# on before installing and is off now, put it back as it was. (Never `am force-stop` the launcher for this reason.)
keys_after=$("$ADB" shell settings get secure enabled_accessibility_services | tr -d '\r')
if [[ ":$keys_before:" == *":$KEYS_SERVICE:"* && ":$keys_after:" != *":$KEYS_SERVICE:"* ]]; then
  "$ADB" shell settings put secure enabled_accessibility_services "$keys_before"
  "$ADB" shell settings put secure accessibility_enabled 1
  echo "Remote keys were switched off by the install; switched them back on."
fi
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
