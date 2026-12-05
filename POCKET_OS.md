# Pocket OS — Reader Edition (based on inkOS)

Pocket OS is a reading-first Android launcher for the XTEINK S4, built on
[inkOS](https://github.com/gezimos/inkOS) by gezimos (GPLv3). inkOS's E-Ink and
launcher infrastructure is kept; the Home screen is replaced by the Pocket OS Home.

## Sprint 1 changes
- Branding: app name "Pocket OS", open-book launcher icon, user-visible "inkOS" text.
- Home (`app/src/main/java/com/github/gezimos/inkos/pocket/`): battery status, recent-book
  area (empty state until the Data Hub exists), large clock and date, four fixed shortcuts
  Reader · Transfer · Files · Settings. Shortcuts resolve installed apps by visible label,
  never by hardcoded package names; long-press a shortcut to choose its app. Settings opens
  native Android settings. Long-press empty Home opens Pocket OS (launcher) settings.
- Gestures, app drawer, settings, E-Ink handling: unchanged inkOS behaviour.
- `BuildConfig.POCKET_HOME` switches back to the inkOS Home if needed.

## Builds
`.github/workflows/pocket-apk.yml` builds a signed release APK on every push to `main`
and publishes it as a pre-release. For update-compatible builds set repository secrets RELEASE_KEYSTORE_BASE64,
RELEASE_KEYSTORE_PASSWORD, RELEASE_KEY_ALIAS, RELEASE_KEY_PASSWORD. Without them each build uses a temporary key (installable, but not as an update).

Licence: GPLv3 (inherited from inkOS). See LICENSE.
