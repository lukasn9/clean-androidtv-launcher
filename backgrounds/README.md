# Backgrounds

Photo backgrounds for the home screen. Each subfolder is a category and becomes its own section in
**Settings > Background**, named after the folder: `nature` shows as "Nature", `deep_space` as "Deep Space".
A number prefix sets the order and is hidden: `01_nature`, `02_earth`.

Photos aren't named in the app (they're picked by their thumbnail), so file names don't matter.

**Format:** 16:9, at least 1920 × 1080 (larger is fine, it gets scaled down). JPEG, PNG, HEIC, WebP or TIFF.

`scripts/images.sh` (run by `scripts/install.sh`) prepares new photos **in place**: centre-crops to 16:9, scales
down to 1920 × 1080, the TV's UI resolution (never up), converts to sRGB and saves as JPEG, replacing the original. Photos it already
prepared are left alone. The app bundles this folder directly at build time, so there is no second copy, and the
launcher decodes each photo at the screen's resolution and centre-crops again if the screen isn't 16:9.
It also makes a 240 × 135 thumbnail of each photo in `<category>/thumbs/` for the Settings pickers (rebuilt when
the photo changes, removed with it). Don't edit or add files there by hand, and don't name a category `thumbs`.
Keep the subject near the middle and the bottom half calm: the app grid sits there.
