# Screensavers

Photos for Clean Launcher's own screensaver ("Photos"). Each subfolder is a collection you can pick in
**Settings > Screensaver > Collection** ("All photos" shuffles every folder). Folder names are shown the same way
as background categories: `nature` → "Nature", `01_earth_from_above` → "Earth From Above".

**Format:** 16:9, at least 1920 × 1080 (larger is fine, it gets scaled down). JPEG, PNG, HEIC, WebP or TIFF.

`scripts/images.sh` (run by `scripts/install.sh`) prepares new photos in place, the same way as backgrounds:
16:9, at most 1920 × 1080, JPEG, replacing the original. The screensaver pans and zooms each photo slowly for
15 seconds, cross-fades to the next and shows the time in the bottom-left corner, so keep that corner calm.

It also makes a 240 × 135 thumbnail of each photo in `<collection>/thumbs/` for the Settings pickers (rebuilt when
the photo changes, removed with it). Don't edit or add files there by hand, and don't name a category `thumbs`.

With no photos here, the screensaver uses the background photos, and with none of those, the gradient presets.
