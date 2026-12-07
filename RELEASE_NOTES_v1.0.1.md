# Pocket OS v1.0.1

**Build 30 · 7 December 2026**

A maintenance release focused on making EPUB library scanning more resilient.

> A little more out of your XTEINK S4.

## What's changed

### Fixed — EPUB library scanning

- **More resilient EPUB metadata parsing.** A malformed or non-standard `META-INF/container.xml` no longer causes the metadata scan to fail immediately.
- **Fallback OPF discovery.** If the declared OPF path cannot be read, Pocket OS attempts to locate an OPF file elsewhere in the EPUB archive.
- **Per-book error isolation.** If metadata extraction fails for an individual EPUB, the rest of the library scan can continue.
- **Filename fallback.** Books with unreadable metadata can still appear in the library using their filename as a fallback title.

These changes are designed to prevent one problematic EPUB from interrupting the discovery of other books. EPUB files are read only; Pocket OS does not modify them.

## Device validation

- Tested on the **XTEINK S4**.
- Build 30 was produced successfully by the GitHub Actions APK workflow.
- Release APK uses the repository's stable signing key.

## Build information

| Item | Value |
|---|---|
| Product release | Pocket OS v1.0.1 |
| CI build | 30 |
| Android app version name | `0.6-pocket.17` |
| Build commit | `183c826b69bdd1fb5b85ebf618162a92ca2eb16a` |
| Signing | Stable release key |
| Device | XTEINK S4 |

*Note: v1.0.1 is the Pocket OS product release label. The Android `versionName` embedded in this build remains `0.6-pocket.17`; the CI build number is 30.*

## Installation

1. Download the APK from the [Pocket OS build 30 release](https://github.com/varrelv/pocket-os/releases/tag/pocket-build-30).
2. Transfer the APK to your XTEINK S4 using its wireless file-transfer method.
3. Open the APK on the device and approve installation if Android asks.

Because this build is signed with the stable release key, it can update an existing installation signed with the same key.

## Credits

Pocket OS is a reading-enhanced fork of [inkOS](https://github.com/gezimos/inkOS), distributed under GPL-3.0. See [ASSET_CREDITS.md](ASSET_CREDITS.md) for third-party asset credits.
