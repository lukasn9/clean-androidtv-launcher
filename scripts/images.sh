#!/usr/bin/env bash
# Prepare the photos in backgrounds/<category>/ and screensavers/<collection>/ IN PLACE: each one is centre-cropped
# to 16:9, scaled down to at most 1920x1080 (never up), converted to sRGB and saved as JPEG, replacing the original.
# The app bundles these folders as they are (see app/build.gradle.kts), so there is no second copy.
# Already-prepared photos (16:9, at most 1920 wide, .jpg) are skipped, so running it again is cheap.
# Each photo also gets a small thumbnail in <category>/thumbs/<name>.jpg, shown in the Settings pickers, so the app
# never decodes a full photo just to draw a swatch. Thumbnails are rebuilt when missing or older than the photo,
# and removed when their photo is gone.
# Uses sips on macOS, or ImageMagick (magick / convert) anywhere else.
# Usage: scripts/images.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
MAX_W=1920 # the TV draws its UI at 1920x1080; larger only grows the APK
MIN_W=1600 # below this, warn: it will look soft on a 1080p screen
QUALITY=90
THUMB_W=240 THUMB_H=135 THUMB_QUALITY=80 # Settings swatches are ~70x40dp, ~150x85 px when focused
SRGB="/System/Library/ColorSync/Profiles/sRGB Profile.icc" # ships with macOS

if command -v sips >/dev/null; then TOOL=sips
elif command -v magick >/dev/null; then TOOL=magick
elif command -v convert >/dev/null && command -v identify >/dev/null; then TOOL=convert
else
  echo "images: needs sips (macOS) or ImageMagick; skipping." >&2
  exit 0
fi
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
shopt -s nullglob nocaseglob

size() { # prints "width height"
  case "$TOOL" in
    sips) sips -g pixelWidth -g pixelHeight "$1" | awk '/pixelWidth/{w=$2} /pixelHeight/{h=$2} END{print w, h}' ;;
    magick) magick identify -format '%w %h\n' "$1[0]" | head -1 ;;
    convert) identify -format '%w %h\n' "$1[0]" | head -1 ;;
  esac
}

# $1 source, $2 output, $3 $4 source size, $5 $6 target size, $7 optional JPEG quality: scale to cover the target, crop the rest from the centre.
render() {
  local src="$1" out="$2" w="$3" h="$4" tw="$5" th="$6"
  if [[ $TOOL == sips ]]; then
    local scale match=()
    if (( w * th > h * tw )); then scale=(--resampleHeight "$th"); else scale=(--resampleWidth "$tw"); fi
    [[ -f "$SRGB" ]] && match=(--matchTo "$SRGB")
    sips -s format jpeg -s formatOptions 100 "${match[@]}" "${scale[@]}" "$src" --out "$TMP/scaled.jpg" >/dev/null
    sips --cropToHeightWidth "$th" "$tw" -s format jpeg -s formatOptions "${7:-$QUALITY}" "$TMP/scaled.jpg" --out "$out" >/dev/null
  else
    local im=(magick); [[ $TOOL == convert ]] && im=(convert)
    "${im[@]}" "$src[0]" -auto-orient -colorspace sRGB -resize "${tw}x${th}^" -gravity center -extent "${tw}x${th}" \
      -strip -quality "${7:-$QUALITY}" "$out"
  fi
}

process() { # $1 = backgrounds | screensavers
  local dir="$ROOT/$1" done=0 kept=0 img w h cw tw th base out
  [[ -d "$dir" ]] || return 0
  for img in "$dir"/*/*.{jpg,jpeg,png,heic,heif,webp,tif,tiff}; do
    read -r w h < <(size "$img")
    if [[ -z "$w" || -z "$h" ]]; then echo "  skipped (unreadable): ${img#$ROOT/}" >&2; continue; fi
    # Largest centred 16:9 area, then at most MAX_W wide; width a multiple of 16 so the height is exact.
    if (( w * 9 > h * 16 )); then cw=$(( h * 16 / 9 )); else cw=$w; fi
    tw=$(( (cw < MAX_W ? cw : MAX_W) / 16 * 16 ))
    th=$(( tw * 9 / 16 ))
    base="${img%.*}"
    out="$base.jpg"
    if [[ "$img" == *.jpg && $w == "$tw" && $h == "$th" ]]; then kept=$((kept + 1)); continue; fi
    (( tw < MIN_W )) && echo "  warning: ${img#$ROOT/} is only ${w}x${h}; it will look soft." >&2
    render "$img" "$TMP/out.jpg" "$w" "$h" "$tw" "$th"
    [[ "$img" != "$out" ]] && rm "$img" # e.g. photo.png -> photo.jpg
    mv "$TMP/out.jpg" "$out"
    echo "  ${out#$ROOT/}  ${w}x${h} -> ${tw}x${th}"
    done=$((done + 1))
  done
  echo "$1: $done prepared, $kept already done."
  thumbs "$dir"
}

thumbs() { # $1 = folder of categories; photos there are already prepared
  local made=0 img name thumb cat w h
  for img in "$1"/*/*.jpg; do
    name="$(basename "${img%.*}")"
    thumb="$(dirname "$img")/thumbs/$name.jpg"
    [[ -f "$thumb" && "$thumb" -nt "$img" ]] && continue
    mkdir -p "$(dirname "$thumb")"
    read -r w h < <(size "$img")
    render "$img" "$thumb" "$w" "$h" "$THUMB_W" "$THUMB_H" "$THUMB_QUALITY"
    made=$((made + 1))
  done
  for thumb in "$1"/*/thumbs/*.jpg; do # thumbnails whose photo was removed
    cat="$(dirname "$(dirname "$thumb")")"
    [[ -f "$cat/$(basename "$thumb")" ]] || { rm "$thumb"; echo "  removed ${thumb#$ROOT/}"; }
  done
  for cat in "$1"/*/thumbs; do rmdir "$cat" 2>/dev/null || true; done
  (( made )) && echo "  $made thumbnails made."
  return 0
}

process backgrounds
process screensavers
