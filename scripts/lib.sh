# Shared setup for the scripts: finds adb, Java and the TV with nothing tied to one machine.
# Sourced, not run. Per-machine settings go in scripts/tv.local (git-ignored), e.g.  TV_SERIAL=192.168.1.20:5555
#
# After sourcing: $ADB is the adb binary, ANDROID_SERIAL is the TV (once use_tv has run), and JAVA_HOME /
# ANDROID_HOME are set when they could be found and weren't already.

SCRIPTS_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$SCRIPTS_DIR/.." && pwd)"
# shellcheck disable=SC1091
[[ -f "$SCRIPTS_DIR/tv.local" ]] && source "$SCRIPTS_DIR/tv.local"

# The Android SDK: env vars first, then local.properties (Android Studio writes it), then the usual install spots.
find_sdk() {
  local props="$ROOT/local.properties" dir
  local candidates=("${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}")
  [[ -f "$props" ]] && candidates+=("$(sed -n 's/^sdk\.dir=//p' "$props" | sed 's/\\:/:/g; s/\\\\/\//g')")
  candidates+=("$HOME/Library/Android/sdk" "$HOME/Android/Sdk" "${LOCALAPPDATA:-}/Android/Sdk")
  for dir in "${candidates[@]}"; do
    [[ -n "$dir" && -d "$dir/platform-tools" ]] && { echo "$dir"; return 0; }
  done
  return 1
}

find_adb() {
  if [[ -n "${ADB:-}" ]]; then echo "$ADB"; return 0; fi
  if command -v adb >/dev/null; then command -v adb; return 0; fi
  local sdk
  if sdk="$(find_sdk)"; then
    for bin in "$sdk/platform-tools/adb" "$sdk/platform-tools/adb.exe"; do [[ -x "$bin" ]] && { echo "$bin"; return 0; }; done
  fi
  echo "adb not found. Install the Android SDK platform-tools, or set ANDROID_HOME or ADB." >&2
  return 1
}

# Gradle needs a JDK 17+: JAVA_HOME, else the JDK bundled with Android Studio (what the project is built with;
# a much newer system JDK can be too new for Gradle), else java on PATH.
java_ok() { # $1 = java binary; true if it runs and is version 17+
  local v
  v="$("$1" -version 2>&1 | awk -F'"' '/version/ { print $2; exit }')" || return 1
  [[ "${v%%.*}" =~ ^[0-9]+$ ]] && (( ${v%%.*} >= 17 ))
}

find_java() {
  [[ -n "${JAVA_HOME:-}" ]] && return 0
  local jbr
  for jbr in \
    "/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
    "$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
    "/opt/android-studio/jbr" "$HOME/android-studio/jbr" "/usr/local/android-studio/jbr" \
    "${PROGRAMFILES:-}/Android/Android Studio/jbr"; do
    { java_ok "$jbr/bin/java" || java_ok "$jbr/bin/java.exe"; } 2>/dev/null && { export JAVA_HOME="$jbr"; return 0; }
  done
  # macOS has a /usr/bin/java stub even with no JDK installed, so actually run it.
  command -v java >/dev/null && java_ok java && return 0
  echo "No Java found. Install JDK 17+ or Android Studio, or set JAVA_HOME." >&2
  return 1
}

# Picks the TV: TV_SERIAL / ANDROID_SERIAL (connecting first if it's ip:port or host:port), else the only device
# adb has. Exports ANDROID_SERIAL so every later adb call goes to it.
use_tv() {
  local target="${ANDROID_SERIAL:-${TV_SERIAL:-}}" devices count
  if [[ -n "$target" ]]; then
    [[ "$target" == *:* ]] && { "$ADB" connect "$target" >/dev/null 2>&1 || true; }
    export ANDROID_SERIAL="$target"
    return 0
  fi
  devices="$("$ADB" devices | awk 'NR > 1 && $2 == "device" { print $1 }')"
  count="$(printf '%s' "$devices" | grep -c . || true)"
  if [[ "$count" == 1 ]]; then export ANDROID_SERIAL="$devices"; return 0; fi
  if [[ "$count" == 0 ]]; then
    echo "No TV connected. Run 'adb connect <tv-ip>:5555', or put TV_SERIAL=<tv-ip>:5555 in scripts/tv.local." >&2
  else
    echo "Several devices connected:" $devices ". Set TV_SERIAL (or ANDROID_SERIAL) to pick one." >&2
  fi
  exit 1
}

ADB="$(find_adb)" || exit 1
# Let Gradle find the SDK on machines without local.properties.
if [[ -z "${ANDROID_HOME:-}" && ! -f "$ROOT/local.properties" ]]; then
  sdk="$(find_sdk)" && export ANDROID_HOME="$sdk"
fi
