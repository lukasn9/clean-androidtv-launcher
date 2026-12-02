#!/usr/bin/env bash
# Turn the photos in backgrounds/<category>/ into home-screen backgrounds bundled with the app.
# Each image is scaled to cover 1920x1080 (the TV's UI resolution), centre-cropped to 16:9, converted to sRGB
# and saved as JPEG in app/src/main/assets/backgrounds/<category>/. Unchanged images are skipped, and outputs
# whose source was deleted are removed. Needs macOS (uses sips).
# Usage: scripts/backgrounds.sh [--force]
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$ROOT/backgrounds"
OUT="$ROOT/app/src/main/assets/backgrounds"
W=1920
H=1080
QUALITY=88
SRGB="/System/Library/ColorSync/Profiles/sRGB Profile.icc"
FORCE=0; [[ "${1:-}" == "--force" ]] && FORCE=1

command -v sips >/dev/null || { echo "sips not found (macOS only); skipping backgrounds." >&2; exit 0; }
[[ -d "$SRC" ]] || exit 0
mkdir -p "$OUT"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT

made=0; kept=0
shopt -s nullglob nocaseglob
for dir in "$SRC"/*/; do
  category="$(basename "$dir")"
  mkdir -p "$OUT/$category"
  for img in "$dir"*.{jpg,jpeg,png,heic,heif,webp,tif,tiff}; do
    name="$(basename "${img%.*}")"
    out="$OUT/$category/$name.jpg"
    if [[ $FORCE == 0 && -f "$out" && "$out" -nt "$img" ]]; then kept=$((kept + 1)); continue; fi
    read -r w h < <(sips -g pixelWidth -g pixelHeight "$img" | awk '/pixelWidth/{w=$2} /pixelHeight/{h=$2} END{print w, h}')
    if (( w < W || h < H )); then
      echo "warning: $category/$(basename "$img") is ${w}x${h}, smaller than ${W}x${H}; it will be upscaled." >&2
    fi
    # Scale so the image covers the whole frame, then crop the overflow from the centre.
    if (( w * H > h * W )); then scale=(--resampleHeight "$H"); else scale=(--resampleWidth "$W"); fi
    sips -s format jpeg -s formatOptions "$QUALITY" --matchTo "$SRGB" "${scale[@]}" "$img" --out "$TMP/scaled.jpg" >/dev/null
    sips --cropToHeightWidth "$H" "$W" -s format jpeg -s formatOptions "$QUALITY" "$TMP/scaled.jpg" --out "$out" >/dev/null
    echo "  $category/$name.jpg  (from ${w}x${h})"
    made=$((made + 1))
  done
done

# Drop outputs whose source image or category is gone.
removed=0
for out in "$OUT"/*/*.jpg; do
  category="$(basename "$(dirname "$out")")"
  name="$(basename "${out%.*}")"
  # Glob (not a plain brace list) so the case-insensitive match finds e.g. Photo.JPG.
  found=("$SRC/$category/$name".*)
  if (( ${#found[@]} == 0 )); then rm "$out"; removed=$((removed + 1)); fi
done
find "$OUT" -mindepth 1 -type d -empty -delete
echo "Backgrounds: $made processed, $kept unchanged, $removed removed."
