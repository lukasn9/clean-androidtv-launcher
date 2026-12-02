# Backgrounds

Photo backgrounds for the home screen. Each subfolder is a category and becomes its own section in
**Settings > Background**, named after the folder: `nature` shows as "Nature", `deep_space` as "Deep Space".
A number prefix sets the order and is hidden: `01_nature`, `02_earth`.

Image names become the background names the same way (`misty-forest.jpg` → "Misty Forest").

**Format:** 16:9, ideally 3840 × 2160 (the TV's 4K panel) or larger. JPEG, PNG, HEIC, WebP or TIFF.

`scripts/backgrounds.sh` (run automatically by `scripts/install.sh`) scales each photo to cover 1920 × 1080,
the TV's UI resolution, crops anything outside 16:9 from the centre, converts it to sRGB and writes it to
`app/src/main/assets/backgrounds/`. The launcher also centre-crops at draw time, so a different screen shape still
fills the screen. Keep the subject near the middle and the bottom half calm: the app grid sits there.
