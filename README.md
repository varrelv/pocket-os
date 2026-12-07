# Pocket OS

![Pocket OS on the XTEINK S4: library, growth, focus and growth themes](docs/img/pocket-os-hero.png)

**A little more out of your XTEINK S4.**
A reading-first experience, with the flexibility of Android.

Pocket OS started with a simple thought: what if we could get a little more out of the XTEINK S4?

It's a small, pocketable E-Ink device that makes reading feel wonderfully intentional. But underneath that simple reading experience is an Android foundation with room to do more.

Pocket OS explores that possibility without losing sight of why we bought the device in the first place.

Reading comes first. The rest should make the experience a little more useful, personal and enjoyable, not turn it into another smartphone.

## Product philosophy

**Read something. Write something down. Get something done. Keep growing.**

- **READ**: Your library, reading history, progress and insights. Keep your reading experience at the centre.
- **CREATE**: Capture thoughts, organise notes, manage checklists and make room for focused work.
- **GROW**: Let your reading and completed focus sessions contribute to a small world that grows alongside you.
- **CONNECT**: Bring your device and your other screens together through Pocket Hub, a local companion for supported files and data.

## The idea behind Pocket OS

The word Pocket is intentional. This is a device you can carry with you, keep within reach and make your own.

It is still primarily a reading device. But sometimes you want to write down an idea, remember something for later, organise a few tasks or spend a little time focusing on something that matters.

Pocket OS brings those small experiences closer without asking you to give up the simplicity of E-Ink.

It complements the native XTEINK reading experience rather than replacing it. You can continue using the native reader, choose KOReader if you want it, and retain the flexibility of compatible Android applications.

## A personal project

Pocket OS is a personal project born from curiosity, experimentation and the desire to make a device I enjoy using even more useful.

It has grown through design exploration, Figma-assisted workflows, coding and plenty of iteration.

It's not a commercial product or a claim that the XTEINK S4 needs fixing. It's simply one way of exploring what the device can become.

If you find something useful, spot something that could be better or want to contribute, you're very welcome.

## Features

- **Library and reading:** gallery and list views, covers, reading history and Reading Insights (Today, Stats, Calendar, Books, Growth).
- **Reader choice:** the native XTEINK reader stays the default path. KOReader is optional. Compatible reader apps can be chosen as default.
- **Notes, checklist and focus:** plain-text notes with #tags, checklists and To-Do lists, and a Focus timer.
- **Growth:** three worlds (Botanical Forest, Living Aquarium, Farmstead) that grow from completed focus sessions and reading time, with weekly recaps you can share as a story image.
- **Pocket Hub:** an on-demand local web companion for your library, highlights, notes, tasks, files and stories.
- **Settings:** Pocket OS settings for Appearance, Home, Reading, Productivity, Growth and Pocket Hub, plus shortcuts to Android settings.

Screenshots are not yet included in this beta.

## XTEINK S4 specifications and compatibility

| | |
|---|---|
| Device | XTEINK S4 |
| Android | 11 |
| Screen | 480 × 800, 219 dpi, E-Ink |
| CPU | 32-bit ARM (`armeabi-v7a`) |
| Install | APK sideload. Google Play is not required. |

Other devices are not supported or tested.

## Installation and first-run setup

1. Download the latest pre-release APK from the [Releases](https://github.com/varrelv/pocket-os/releases) page.
2. Allow installs from this source, then install the APK on the S4.
3. Open Pocket OS. The first-run setup walks you through Wi-Fi (optional), your reader, optional KOReader, permissions and a few essentials. Every step can be skipped and changed later in Settings.

## Native reader and optional KOReader

- The native XTEINK reader works on its own. Pocket OS does not replace it.
- KOReader is optional. If you choose to install it, Pocket OS fetches the official latest stable release, checks its checksum, and hands it to Android's installer. Nothing installs silently.
- Pocket OS reads compatible reader-generated history and statistics. It does not assume every reader shares its data, and it never edits reading data.

## Pocket Hub and local data

- Pocket Hub is an on-demand local web server. It starts when you open the Pocket Hub screen and stops when you leave, stop it, or lose Wi-Fi. It is not always on.
- You pair a browser with a code or QR shown on the S4. Your phone or computer talks directly to the S4 on the same Wi-Fi.
- Nothing is uploaded to a cloud service.

## Privacy and permissions

- Notes, tasks, focus sessions and preferences are stored on the device.
- All-files access lets Pocket OS find your books and reading history. It reads them and does not change your books.
- Install-apps permission is only used to install KOReader, and only if you choose it.

## Beta status and known limitations

This is a **beta**. It is not labelled stable.

- The vendor Settings screen can draw clipped when opened from Pocket OS. Deep links are provided as a workaround.
- The KOReader download depends on the official release layout and checksums. Its install path has not been verified end to end in every case.
- Pocket Hub is designed for the same Wi-Fi network. Behaviour on other networks is not tested.

Please report what you find (see below).

## Support the project

If Pocket OS is useful to you, you can support its development on [Ko-fi](https://ko-fi.com/varrelvendira).

## Contributing and bug reports

Open an issue at [github.com/varrelv/pocket-os/issues](https://github.com/varrelv/pocket-os/issues). Please include your S4 software version, what you did, and what you expected. Pull requests are welcome.

## Credits and licences

- Pocket OS is a fork of [inkOS](https://github.com/gezimos/inkOS) by gezimos, licensed under the GNU GPL v3. Pocket OS keeps that licence and the upstream attribution.
- Growth world sprites come from third-party packs. See [ASSET_CREDITS.md](ASSET_CREDITS.md) for each pack's creator, licence and attribution, including items still being verified.
- Pocket OS's design and changelog are listed in [POCKET_OS.md](POCKET_OS.md) and [CHANGELOG.md](CHANGELOG.md).

Thanks to the creators of Seedgrown (Kestrelworks) and Pixel Farm Animals (reodesuxz).

---

## About inkOS (upstream)

<div style="text-align: center;">
	<img src="docs/img/inkos.svg" alt="inkOS logo" height="48">
	<h2>inkOS - Text based & E-ink friendly Android Launcher </h2>
    <table>
        <tr>
            <td><img src='fastlane/metadata/android/en-US/images/phoneScreenshots/0.png' height='300' alt=""></td>
            <td><img src='fastlane/metadata/android/en-US/images/phoneScreenshots/1.png' height='300' alt=""></td>
            <td><img src='fastlane/metadata/android/en-US/images/phoneScreenshots/2.png' height='300' alt=""></td>
            <td><img src='fastlane/metadata/android/en-US/images/phoneScreenshots/3.png' height='300' alt=""></td>
        </tr>
        <tr>
            <td><img src='fastlane/metadata/android/en-US/images/phoneScreenshots/4.png' height='300' alt=""></td>
            <td><img src='fastlane/metadata/android/en-US/images/phoneScreenshots/5.png' height='300' alt=""></td>
            <td><img src='fastlane/metadata/android/en-US/images/phoneScreenshots/6.png' height='300' alt=""></td>
            <td><img src='fastlane/metadata/android/en-US/images/phoneScreenshots/7.png' height='300' alt=""></td>
        </tr>
    </table>

</div>

[Documentation](DOCUMENTATION.md) | [Video demo](https://www.youtube.com/watch?v=dAmHJ5aFLWA)

# Tested on Android 10 to 16.

It works well with these minimal/dumbphone devices:

- Mudita Kompakt
- LightPhone 3 (tested on emulator)
- QIN F22
- Cat S22 flip


# Downloading


You can download the apk directly on the Release section on the rightside of github, or you can use a manager like IzzyOnDroid. It might come on F-Droid in the future once I figure it out.

[<img src="https://gitlab.com/IzzyOnDroid/repo/-/raw/master/assets/IzzyOnDroid.png" alt="Get it on IzzyOnDroid" height='60' >](https://apt.izzysoft.de/fdroid/index/apk/app.inkos)

# Forked with extra features

### Features

**Home Screen**
- Multi-page home screen support.
- 9 clock styles: Default, Flip, Boxed, Round, Split, Horizontal, Box Outline, Analog, Stacked.
- Dual clocks with configurable timezone offset.
- Per-element alignment: clock, date, apps, and quote each align independently (left/center/right).
- 7 bottom widget types: Quote, Calendar Events, Android Widget, Shortcuts, Total Usage, Page Dots, or Disabled.
- Audio widget: appears on playback, persists when paused, dismissible.
- Embed any native Android widget with adjustable height and margins.
- Separators (empty space, em dash, dots) for visual grouping.
- Edit Mode: tap any element to open its settings live on screen.

**App Drawer**
- A-Z sidebar for quick alphabetical navigation.
- Sort by A-Z, most used, or last used.
- Multi-source search: apps, contacts, web, device settings, music, and files.
- Auto-launch single search results. Auto-show keyboard option.
- Long-press menu: uninstall, rename, hide, lock, app info.
- Hide apps already on the home screen from the drawer.
- App shortcuts and pinned shortcuts from third-party apps.

**Fonts & Typography**
- Per-element font: clock, date, apps, quote, notifications, settings each get their own font family and size.
- Universal font mode: set one font for everything, then customize individual elements.
- Custom .ttf/.otf files from device storage.
- App name modes: normal, lowercase, UPPERCASE.

**Themes & Look**
- 15 one-tap theme presets. Custom text and background colors for light and dark mode.
- Light, Dark, and System theme modes with independent light/dark color settings.
- Wallpaper support with background opacity slider.
- 4 icon modes: Text letters, System adaptive, System tinted (monochrome), Icon Packs.
- Icon shapes: pill, rounded, square.
- Text islands: pill-shaped backgrounds behind text elements, with color inversion.
- Theme export/import (JSON).

**Gestures**
- 4 swipe directions + double tap + clock/date/quote tap, each assignable to 15+ actions.
- Actions: open app, drawer, notifications, recents, simple tray, hub, settings, e-ink refresh, brightness toggle, lock screen, quick settings, power dialog, restart, exit inkOS, toggle private space, toggle work profile.
- Configurable short/long swipe sensitivity thresholds.
- Edge swipe back gesture.
- Volume keys for page navigation (essential for E-ink/keypad devices).

**Notifications**
- Notification badges (*) next to app names with pending notifications.
- Label notifications: actual message content below app names.
- Media playing indicator with track name display.
- Letters: full-screen notification reader with vertical paging and keyboard/DPAD shortcuts.
- Simple Tray: paginated notification tray with per-page density and bottom navigation.
- Hub: device status dashboard (battery, WiFi, Bluetooth, storage, brightness, DND).
- Three independent per-app allowlists (home badges, letters, simple tray).
- Chat options: toggle sender name, group name, message preview independently.

**Recents**
- Recent apps and usage statistics with time/money/coffee display modes.
- Filter by today, this week, this month, or all time.

**E-Ink & Hardware**
- Auto screen refresh after exiting apps (configurable delay, home-only option).
- 4 E-ink display modes: Disabled, Contrast, Clear, Reading (Mudita Kompakt).
- T9, D-pad, and QWERTY keyboard navigation support.
- UI scale modes: Auto, Tiny, Small, Medium, Normal, Big, Large, Extra Large.

**Advanced**
- Backup/restore all settings. Theme-only export/import.
- Show/hide status bar and navigation bar independently.
- Haptic feedback toggle.

## Permissions

> [!NOTE]
> inkOS does not request internet access and does not collect or transmit any data.

| Permission | Why |
|---|---|
| `QUERY_ALL_PACKAGES` | List all installed apps |
| `REQUEST_DELETE_PACKAGES` | Uninstall apps (requires user confirmation) |
| `EXPAND_STATUS_BAR` | Expand/collapse status bar via gestures |
| `VIBRATE` | Haptic feedback |
| `SET_WALLPAPER` | Set wallpapers |
| `USE_BIOMETRIC` | PIN/fingerprint lock for apps and settings |
| `WRITE_SETTINGS` | Brightness control (Simple Tray) |
| `CAMERA` | Flashlight toggle (Simple Tray) |
| `READ_PHONE_STATE` | Cellular signal display (Simple Tray) |
| `MODIFY_AUDIO_SETTINGS` | Volume control (Simple Tray) |
| `ACCESS_WIFI_STATE` | WiFi status (Simple Tray) |
| `CHANGE_WIFI_STATE` | WiFi toggle (Simple Tray) |
| `BLUETOOTH` | Bluetooth status (Hub, API 30 and below) |
| `BLUETOOTH_ADMIN` | Bluetooth admin (Hub, API 30 and below) |
| `BLUETOOTH_CONNECT` | Bluetooth device info (Hub) |
| `PACKAGE_USAGE_STATS` | Recent/most-used apps (Recents screen) |
| `READ_CONTACTS` | Contact search in app drawer |
| `READ_CALENDAR` | Calendar events widget |
| `READ_MEDIA_IMAGES` | Wallpaper selection |
| `READ_MEDIA_AUDIO` | Music search in app drawer |
| `READ_EXTERNAL_STORAGE` | Media access (Android 12 and below) |
| `BIND_APPWIDGET` | Embed Android widgets on home screen |
| `INSTALL_SHORTCUT` | Legacy shortcut pinning |
| `ACCESS_HIDDEN_PROFILES` | Android 15+ Private Space |

## Built With

| Component | Details |
|---|---|
| **Language** | Kotlin 2.1.20 |
| **UI** | Jetpack Compose 1.10.4, Material3 1.4.0 |
| **Build** | AGP 8.10.1 |
| **Target SDK** | API 26 - 36 (Android 8.0 - 16) |

## License

inkOS is open source under the GPLv3 license, giving you the freedom to use, study, modify, and
distribute it. The Copyleft provision ensures these freedoms remain intact, so inkOS will always be
fully open source and customizable by anyone.

## Credits

Originally forked from [mLauncher](https://github.com/DroidWorksStudio/mLauncher), itself a fork of [Olauncher](https://github.com/tanujnotes/Olauncher). At this point inkOS is pretty much its own thing.

## Support the project

<table><tr>
<td><a href="https://buymeacoffee.com/gezimos"><img src="others/bmc-button.png" alt="Buy me a coffee" height="40" style="max-width:200px;"></a></td>
<td valign="middle">inkOS is free, open source, and ad-free forever. If it's made your phone better, consider supporting development.</td>
</tr></table>
