# Pocket OS: product notes

Pocket OS is a fork of inkOS (GPL-3.0, by gezimos) for the XTEINK S4. This file describes the current state of the fork. The upstream license and credits in LICENSE and README remain unchanged.

## Target
- XTEINK S4: Android 11, armeabi-v7a, 480×800, 219 dpi.
- Sideload only. No USB debugging required.

## What is in the build
- **Home:** Pocket OS Home with a book carousel, a dashboard module (Checklist, To-Do or Notes), and a dock: Reader, Productivity, Hub, Settings and Apps. Physical Home key: short press is Back, long press opens the App Drawer.
- **Read:** My Library (gallery or list), Reading Insights (Today, Stats, Calendar, Books, Growth), reading history from KOReader files (read-only).
- **Reader:** books open in the default reader chosen in Settings. The native XTEINK reader and KOReader are both supported; other EPUB/PDF apps are listed when installed.
- **Create:** Notes, Checklist and To-Do, Focus timer (only fully run sessions count).
- **Grow:** Botanical Forest, Living Aquarium and Farmstead. Points come from Focus minutes and KOReader reading time. Weekly recaps are stored and can be shared.
- **Connect:** Pocket Hub, an on-demand local web server bound to the Wi-Fi address. Pairing by code or QR. Starts when the screen opens, stops on leave, Stop, 3-minute idle lease or Wi-Fi loss.
- **Settings:** Device, Applications, Pocket OS, System and More. Vendor Settings is hidden from the drawer; Pocket OS Settings replaces it.
- **Setup:** first-run wizard (skippable, resumable). Optional KOReader installer.

## Status
- Working in code, not yet verified on an S4: most features above.
- Partially working: vendor Settings screen can draw clipped when opened from Pocket OS.
- Unverified: KOReader release asset naming and checksum availability; the install path end to end.

## Data
- Local only. Notes, tasks and focus are in `pocket.db`. Preferences are in SharedPreferences.
- KOReader data is read-only. Reading data is never copied or migrated.
- No cloud service. Hub is local-only.

## Build and release
- GitHub Actions, workflow `.github/workflows/pocket-apk.yml`, stable release key.
- Each push to main publishes a `pocket-build-N` pre-release with the APK.
- Licensed sprite assets come from a private repository at build time and are not committed.
