# Pocket OS Reader — Technical Plan

Status: discovery and product/technical direction documented; implementation has not started.

Target device: XTEINK S4 (Android 11, `armeabi-v7a`, 480 × 800, 219 dpi).

## Decision

Build a first-party Pocket OS reading experience by adapting the KOReader Android application and frontend, rather than writing a new EPUB engine or trying to reuse CrossPoint/CrossInk firmware. The user-facing experience should feel native to Pocket OS. The initial technical recommendation is a separately buildable Pocket OS Reader Android package, launched directly from Pocket OS Library using Android's document-opening flow. This is not yet a decision to merge KOReader's runtime into the Pocket OS launcher APK: KOReader is a full Android/Lua application with native dependencies and its own build/release pipeline, not a drop-in Android library.

Keep the current external-reader route as a fallback until the new reader passes device testing.

## Important discovery: KOSync and reading statistics are different data paths

**KOSync is mandatory and must be retained.** KOReader's `kosync.koplugin` provides account authentication, push/pull of a document position, percentage, device name and device ID, plus configurable server URL and sync behavior. Its current defaults include auto-sync off and binary document matching. Preserve the plugin and its settings/behaviors; do not replace it with a Pocket OS-specific sync implementation.

However, **KOSync is not the source of the detailed reading statistics currently used by Pocket OS**. The current Pocket OS implementation reads KOReader's local `statistics.sqlite3` database. In particular:

- `app/src/main/java/com/github/gezimos/inkos/pocket/insights/KoStats.kt` locates `koreader/settings/statistics.sqlite3` or `koreader/statistics.sqlite3`.
- It snapshots the database and its WAL/SHM files, opens the copy read-only, and reads `page_stat_data` and `book`.
- `GrowthData.reading()` consumes the daily activity derived from this statistics database.
- `GrowthData.focus()` independently reads completed Pocket OS Focus sessions.

Therefore, preserving KOSync alone would **not** preserve the existing Reading Insights and Growth data. The reader must preserve both:
1. the KOSync plugin and its compatible protocol for cross-device reading-position sync; and
2. the local KOReader statistics database format, data collection and a stable, readable storage location for Pocket OS.

KOSync's standard progress payload is position-oriented. It does not, by itself, synchronize the detailed page-duration records that Pocket OS currently uses for reading minutes, sessions, calendar activity and Growth. Do not promise cross-device aggregation of those statistics unless a separate, explicitly designed stats-sync mechanism is implemented and tested.

**Important possible exception: CrossPoint Sync statistics integration.** If the user's current statistics workflow uses the CrossPoint Sync server together with its companion KOReader statistics plugin (rather than only Pocket OS's local database reader), that companion plugin is a separate compatibility requirement. Its published documentation describes uploading reading time, daily activity and page history after a successful ordinary KOSync progress upload, using a dedicated server endpoint. In that setup, preserving the built-in KOSync plugin alone is not enough: preserve or deliberately port the companion statistics plugin, its expected endpoint/payload, and the server-side compatibility. The server must support the corresponding stats endpoint. Confirm whether this is the user's actual setup before implementation; do not assume the stock KOSync protocol carries those statistics.

## What exists in Pocket OS today

- `PocketBooks.kt` opens EPUBs with `ACTION_VIEW` and the selected default reader package.
- `ReaderApps.kt` discovers installed reader apps, recognizes KOReader and supports an explicit default-reader selection.
- `KoReaderInstaller.kt` fetches the official KOReader release and selects a 32-bit ARM APK for the S4.
- `KoStats.kt` reads the KOReader statistics database read-only.
- `GrowthData.kt` derives reading Growth from `InsightsData`; it does not derive reading Growth from KOSync server responses.

These components provide a useful integration seam. The existing Library should continue to open a book through a reader package; the first-party reader can become the preferred target once it is stable.

## Proposed architecture

### Reader application

Maintain a KOReader-based reader as a separately buildable Android application/repository (or a clearly isolated upstream subtree if later justified). This keeps KOReader's Lua frontend, native libraries, Android wrapper and release process intact, and makes upstream rebasing and AGPL source distribution more manageable.

The reader should:
- retain KOReader's EPUB/document rendering and mature pagination;
- retain the built-in KOSync plugin, client, protocol and settings;
- provide a Pocket OS-focused default interface with progressive disclosure (simple reading controls first, advanced controls available but not foregrounded);
- preserve the statistics database and the page-record collection used by Pocket OS;
- keep an accessible document-opening intent for Pocket OS Library;
- support Android ARM 32-bit and the S4's E Ink constraints.

Do not attempt to embed the KOReader runtime into the Kotlin launcher as a library until a small proof-of-concept demonstrates that this is viable and maintainable.

### Data and storage compatibility

Treat reader data as user data. Before selecting the final Android package ID or KOReader data-directory strategy, verify how the Android build resolves `DataStorage:getSettingsDir()` and where it stores:
- `statistics.sqlite3` and its WAL/SHM files;
- `kosync.lua` (server URL, account credentials/key, auto-sync and matching preferences);
- reading history, bookmarks, highlights, configuration and book sidecars.

Do not change the existing `/koreader` data layout casually. Do not let two reader processes write to the same KOReader data directory concurrently. If the Pocket OS Reader uses a new package ID or data directory, implement and test a safe migration/import path. Never overwrite or delete the user's existing reader data during installation or migration.

### Pocket OS integration

- Add Pocket OS Reader as a recognized first-party reader in `ReaderApps`.
- Make Library book taps open it directly when selected as the default.
- Preserve the existing external-reader chooser/fallback and native XTEINK reader option.
- Keep `KoStats` read-only; it must never modify the reader's live database.
- Ensure Insights refreshes after returning from a reading session so newly written page records are visible.
- Keep Growth based on actual page records and completed Focus sessions; never estimate reading time from time spent with the app open.

## UX direction

Default reading screen:
- book text is the visual priority;
- restrained page/position indicator;
- tap zones and physical-key/page-turn behavior suitable for the S4;
- no persistent toolbar unless requested.

Quick controls:
- font size and typeface;
- line spacing and margins;
- brightness/frontlight only if the device/API actually supports it;
- page/scroll mode and refresh controls appropriate to E Ink.

Advanced settings:
- EPUB layout/rendering controls, document matching and other specialist settings;
- hidden behind a deliberate Advanced section, not removed if they are useful.

Navigation:
- table of contents, bookmarks, highlights and search;
- accessible progress and sync status;
- clear manual Push/Pull actions and user-controlled auto-sync.

## KOSync acceptance criteria

1. The built reader contains the upstream KOSync plugin and its required client/API specification.
2. Existing KOSync server URL and credentials can be retained or migrated without asking the user to create a new account.
3. The user can authenticate, manually push, manually pull and opt into automatic sync.
4. Auto-sync remains user-controlled; preserve upstream defaults and avoid unexpected network activity.
5. Binary/content matching remains available and is the recommended mode for identical book files. Filename matching remains an explicit alternative, not an automatic silent change.
6. Progress sync works with the user's existing KOSync-compatible server, not only the public KOReader server.
7. Test push/pull across two clients with the same EPUB, then test mismatched files, offline use, retry behavior and conflict prompts.
8. Sync errors are visible and do not corrupt local reading progress.
9. No Pocket OS-specific protocol fork is introduced unless there is a documented compatibility reason.

## Reading statistics acceptance criteria

1. The reader writes valid KOReader `statistics.sqlite3` data with the expected `book` and `page_stat_data` schema.
2. Pocket OS can read the database and WAL safely while the reader is closed and, where feasible, while it is open.
3. Existing Insights calculations (daily minutes, unique pages, sessions, books, streaks and date ranges) remain consistent.
4. Growth receives the same genuine reading activity as before; no duplicate or estimated minutes.
5. Upgrade, reinstall and migration preserve historical statistics.
6. If the stats database is moved, Pocket OS discovers the new location and supports migration from the old location.
7. Test timezone/day-boundary behavior and duplicate page records.

## Delivery phases

### Phase 1 — Repository and protocol discovery (done)

- Audited Pocket OS reader launch, optional KOReader installer, statistics reader and Growth data flow.
- Confirmed the distinction between KOSync position sync and local statistics database records.
- Identified the S4 Android ARMv7 target.

### Phase 2 — Product and architecture specification (done)

- Chosen a KOReader-derived first-party reader experience.
- Recommended a separately buildable Android app initially, rather than a speculative in-process embedding.
- Defined data-preservation, KOSync and statistics acceptance criteria.

### Phase 3 — Minimal Android fork proof-of-concept (next)

- Pin an upstream KOReader release/commit.
- Build the unmodified Android ARMv7 APK reproducibly.
- Install beside or in place of the current reader only after package ID, signature and data-directory behavior are understood.
- Confirm EPUB open, page turns, physical controls, E Ink refresh, KOSync login/push/pull and statistics database creation.
- Do not begin broad UI redesign before this proof passes.

### Phase 4 — Pocket OS reader UX

- Simplify the reader home/menus and reading toolbar.
- Implement Pocket OS typography and control hierarchy.
- Keep advanced KOReader capabilities available.
- Preserve all KOSync entry points and plugin settings.

### Phase 5 — Pocket OS integration and data migration

- Add first-party package recognition/default selection.
- Verify SAF/content-URI opening from Pocket OS Library.
- Migrate/import KOSync settings and statistics safely if storage paths change.
- Refresh Insights and Growth when returning from the reader.

### Phase 6 — Device QA and release

- Test on the physical XTEINK S4 (Android 11, ARMv7, 480 × 800).
- Test offline reading, KOSync server compatibility, two-device progress, stats, Growth, upgrades and recovery.
- Publish the corresponding complete source/build instructions and AGPL notices for the modified reader.
- Keep the current Pocket OS build and external-reader fallback available until the reader is proven stable.

## Build and licensing notes

KOReader documents Android build targets including `android-arm`; the S4 requires the 32-bit ARM target, not ARM64. A reader fork must retain upstream notices and comply with AGPL-3.0. Publish the complete corresponding source and build information for every distributed modified APK. Keep KOReader-derived code and unrelated Pocket OS code clearly identified, and review the combined distribution's licence obligations before release.

## Explicit non-goals for the first release

- Reimplementing an EPUB rendering engine.
- Replacing KOSync with a proprietary Pocket OS sync service.
- Claiming that KOSync synchronizes reading-time statistics.
- Removing the existing reader before the new reader passes device QA.
- Porting CrossPoint/CrossInk firmware to Android.
- Reworking unrelated Pocket OS features during the reader proof-of-concept.
