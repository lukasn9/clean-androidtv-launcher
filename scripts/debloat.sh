#!/usr/bin/env bash
# Remove ads, telemetry and bloat from an Android TV and stop idle apps running in the background.
# Everything is per-user (user 0) and reversible with scripts/restore.sh. Packages not on the device are skipped.
# Usage: scripts/debloat.sh [--dry-run]
set -uo pipefail

ADB="${ADB:-$(command -v adb || echo "$HOME/Library/Android/sdk/platform-tools/adb")}"
export ANDROID_SERIAL="${ANDROID_SERIAL:-${TV_SERIAL:-mitv.home:5555}}"
DRY=0; [[ "${1:-}" == "--dry-run" ]] && DRY=1

# Removed for user 0 (pm uninstall -k --user 0). Restore: cmd package install-existing <pkg>
REMOVE=(
  # Xiaomi ads / promoted content
  com.mitv.tvhome.atv                          # PatchWall (Xiaomi content feed)
  com.mitv.tvhome.oemtab                       # Xiaomi tab injected into Google TV home
  com.mitv.tvhome.michannel                    # Mi Channel recommendations
  com.mitv.tvhome.mitvplus                     # Xiaomi TV+ ad-supported channels
  com.xiaomi.mitv.updateservice                # PatchWall update service (re-pushes the above)
  com.xiaomi.android.tvsetup.partnercustomizer # OEM-promoted rows/apps for the launcher
  android.autoinstalls.config.google.gtvpai    # Play auto-install of promoted apps
  # Telemetry
  com.miui.tv.analytics
  com.xiaomi.statistic
  com.miui.misightservice
  # Bloat
  com.google.android.apps.tv.dreamx            # Google Ambient mode screensaver + smart-home panel
  com.google.android.play.games
  com.xiaomi.mitv.manualhelp
  com.xiaomi.floatingframe                     # Store demo mode
  com.xiaomi.mitv.tvmanager                    # TV Manager ("cleaner" app)
  com.xiaomi.mitv.detection                    # Support (Xiaomi diagnostics)
  # (com.android.devicelockcontroller is a protected package on Android 14: cannot be removed or disabled)
)

# Kept installed but not allowed to run in the background (still work normally when opened).
NO_BACKGROUND=(
  com.mitv.livetv                              # Live TV: starts only when selected
  com.mediatek.browservice                     # HbbTV browser for broadcast TV
  com.wbd.hbomax com.plexapp.android com.apple.atve.androidtv.appletv
  com.formulaone.production nl.nos.app tv.twitch.android.app com.internet.tvbrowser
  com.netflix.ninja com.amazon.amazonvideo.livingroom com.google.android.videos
  com.google.android.youtube.tv com.google.android.youtube.tvmusic
)

run() { if ((DRY)); then echo "  would run: adb shell $*"; else "$ADB" shell "$@"; fi; }
has() { "$ADB" shell pm list packages -u "$1" | tr -d '\r' | grep -qx "package:$1"; }
installed() { "$ADB" shell pm list packages "$1" | tr -d '\r' | grep -qx "package:$1"; }

"$ADB" wait-for-device
echo "== Removing ads, telemetry and bloat"
for p in "${REMOVE[@]}"; do
  if installed "$p"; then echo "- $p"; run pm uninstall -k --user 0 "$p"
  elif has "$p"; then echo "  $p (already removed)"; fi
done

echo "== Restricting background execution"
for p in "${NO_BACKGROUND[@]}"; do
  installed "$p" || continue
  echo "- $p"
  run cmd appops set "$p" RUN_ANY_IN_BACKGROUND ignore
  run am force-stop "$p"
done

# Ambient mode is gone: fall back to the built-in basic screensaver instead of a dangling component.
if ! installed com.google.android.apps.tv.dreamx || ((DRY)); then
  echo "== Screensaver -> basic Colors"
  run settings put secure screensaver_components com.android.dreams.basic/com.android.dreams.basic.Colors
  run settings put secure screensaver_default_component com.android.dreams.basic/com.android.dreams.basic.Colors
fi
echo "Done."
