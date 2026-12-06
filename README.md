# clean-androidtv-launcher

A clean, ad-free home screen for Android TV / Google TV, inspired by tvOS.
Built and tested on a Xiaomi Google TV (Android 14).

- Grid of app banners, five per row; the focused one lifts with a soft highlight and its name below.
- Top shelf with a large clock and date over a background you choose: gradient and colour presets, or your own
  photos (see [backgrounds/](backgrounds/README.md)).
- Moving down slides the shelf away, tvOS-style. Back or Home returns to the first app.
- Frosted-glass **navbar** on the left: Settings, Search, Home, Inputs, App Store, pinned apps. Opens with Left from the first
  column, Home while the first app is focused, or holding Home (needs the remote-key service below).
- **Inputs**: a source switcher with a tile per HDMI port and the TV tuner, showing renamed ports, connected devices
  and their state. Opens from the navbar, Settings > Inputs, or the remote's Input key where it has one.
- **Search** finds apps first, then launcher and Android settings, and can hand the search to the App Store.
- **App Store** (see below): search Google Play for TV apps, install, update and uninstall them, inside the launcher.
- **Settings** panel, also opened by the remote's Settings key (remote-key service), one menu per category:
  - Launcher: **Appearance** (background, background dim, app layout, app names), **Home Screen** (apps on Home, sorting, saved
    layouts), **Screensaver**.
  - TV: **Inputs**, **Network** (connection, IP), **Bluetooth & Remotes** (paired devices), **Picture & Sound**
    (volume, system sounds), **Power & Energy** (turn-off timer), **Date & Time** (24-hour, automatic time and
    zone), **Accessibility** (captions, high-contrast text), **About** (device, storage, memory).
  - Each page links to Android's own screen for the rest (picture modes, Wi-Fi networks, pairing…), and a small
    **All Settings** button opens the full Android settings.
- Panels close whenever the launcher leaves the screen (sleep, power-on, switching source, opening an app).
- Long-press OK on an app: **Pin to Navbar**, **Move** (arrows to place, OK to drop), **Hide from Home**, **App Info**,
  **Show Hidden Apps**.
- No recommendations, feeds or sponsored rows. The launcher only goes online for the App Store.

## App Store

A panel in the navbar (and in Search) for getting apps without opening the Play Store app:

- **Search** Google Play's TV catalog. Results are only apps this TV can install, with name, developer, rating,
  downloads and size, marked Get / Update / Installed.
- **Install, update, uninstall.** Each one shows Android's own confirmation popup. Downloads keep going if you open
  another app; the confirmation waits until you're back on the home screen.
- **Updates**: a daily check (and one whenever the store opens) lists installed apps with a newer version on Play,
  with **Update all**. The navbar shows the count.
- **Installed**: every installed app with its version and size.

How it works and its limits:

- It uses [gplayapi](https://gitlab.com/AuroraOSS/gplayapi) (the library behind Aurora Store) with an **anonymous**
  session registered as this TV, so Play serves the TV builds of apps. No Google account is used or needed.
- **Free apps only.** Paid apps, and apps that need a signed-in account, can't be installed.
- Talking to Google Play this way isn't an official API and is against Google Play's terms. Google can rate-limit or
  change it at any time; the store then shows an error until it works again.
- Games that download extra content through Play Asset Delivery may not work.
- The Play Store stays installed and keeps updating apps in the background. Apps you installed from here are updated
  by the App Store (Android 14 asks you to confirm each update of an app the Play Store installed).
- The first install asks you to allow "Install unknown apps" for Clean Launcher (or run
  `scripts/install.sh --allow-installs`).

## Build and install

Needs the Android SDK and Android Studio's bundled JDK. ADB must be connected to the TV
(`adb connect <tv-ip>:5555` after enabling USB/network debugging in Developer options).

```bash
scripts/install.sh               # build, install, open
scripts/install.sh --set-home    # ...and make it the default home screen
scripts/install.sh --stock-home  # switch back to the stock launcher
scripts/install.sh --enable-keys # turn on the remote-key service (hold Home, Settings key)
scripts/install.sh --grant-settings # let launcher Settings change Android settings (screensaver, power, time…)
scripts/install.sh --allow-installs # let the App Store install apps (same as allowing "Install unknown apps")
scripts/images.sh                # process photos in backgrounds/ and screensavers/ (install.sh runs this)
```

The remote-key service is an accessibility service that only filters key events: it watches Home (never blocks it)
and takes over the Settings and Input keys. Turn it off in Settings > Accessibility.

The scripts find adb, the Android SDK and a JDK 17+ on their own (`ANDROID_HOME`, `local.properties`, the usual
install locations, or Android Studio's bundled JDK). With one device connected over adb they use it; otherwise set
`TV_SERIAL`, or put it in `scripts/tv.local` (git-ignored) so you don't have to every time:

```bash
echo 'TV_SERIAL=192.168.1.20:5555' > scripts/tv.local   # your TV's address
```

## Other scripts

| Script | What it does |
| --- | --- |
| `scripts/record.sh [name]` / `scripts/record.sh stop` | Screen-record the TV to `recordings/` (max 3 min per clip). |
| `scripts/debloat.sh [--dry-run]` | Remove ad, telemetry and bloat packages for user 0 and stop idle apps running in the background. |
| `scripts/restore.sh [pkg…]` | Undo `debloat.sh`, fully or per package. |

## License

Copyright (c) 2026 Lukáš Nagy

Clean Launcher is free software: you can redistribute it and/or modify it under the terms of the GNU General Public
License, version 3 or (at your option) any later version. See [LICENSE](LICENSE). It was MIT-licensed before the App
Store was added; the App Store uses gplayapi, which is GPL-3.0.
