# clean-androidtv-launcher

A clean, ad-free home screen for Android TV / Google TV, inspired by tvOS.
Built and tested on a Xiaomi Google TV (Android 14).

- Grid of app banners, five per row; the focused one lifts with a soft highlight and its name below.
- Top shelf with a large clock and date over a background you choose: gradient and colour presets, or your own
  photos (see [backgrounds/](backgrounds/README.md)).
- Moving down slides the shelf away, tvOS-style. Back or Home returns to the first app.
- Frosted-glass **navbar** on the left: Search, Home, pinned apps, Settings. Opens with Left from the first column,
  Home while the first app is focused, or holding Home (needs the remote-key service below).
- **Search** finds apps first, then launcher and Android settings.
- **Settings** panel, also opened by the remote's Settings key (remote-key service):
  - **Background**: gradients, colours and one section per photo folder.
  - **Apps on Home**: switch apps on or off, or **Show all apps**.
  - **Sort Apps**: custom order, name, install date, or how often you open each app.
  - **Saved Layouts**: save, load and delete whole home screens (apps shown, order, sorting, background).
  - A shortcut to the full Android settings.
- Panels close whenever the launcher leaves the screen (sleep, power-on, switching source, opening an app).
- Long-press OK on an app: **Pin to Navbar**, **Move** (arrows to place, OK to drop), **Hide from Home**, **App Info**,
  **Show Hidden Apps**.
- No recommendations, feeds, sponsored rows or network access.

## Build and install

Needs the Android SDK and Android Studio's bundled JDK. ADB must be connected to the TV
(`adb connect <tv-ip>:5555` after enabling USB/network debugging in Developer options).

```bash
scripts/install.sh               # build, install, open
scripts/install.sh --set-home    # ...and make it the default home screen
scripts/install.sh --stock-home  # switch back to the stock launcher
scripts/install.sh --enable-keys # turn on the remote-key service (hold Home, Settings key)
scripts/backgrounds.sh           # process photos in backgrounds/ (install.sh runs this too)
```

The remote-key service is an accessibility service that only filters key events: it watches Home (never blocks it)
and takes over the Settings key. Turn it off in Settings > Accessibility.

Set `ANDROID_SERIAL` (or `TV_SERIAL`) if your TV isn't at `mitv.home:5555`.

## Other scripts

| Script | What it does |
| --- | --- |
| `scripts/record.sh [name]` / `scripts/record.sh stop` | Screen-record the TV to `recordings/` (max 3 min per clip). |
| `scripts/debloat.sh [--dry-run]` | Remove ad, telemetry and bloat packages for user 0 and stop idle apps running in the background. |
| `scripts/restore.sh [pkg…]` | Undo `debloat.sh`, fully or per package. |
