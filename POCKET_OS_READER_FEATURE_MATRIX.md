# Pocket OS Reader: feature matrix (0.7-pocket.19)

Baseline: CrossInk v2.0.0 (uxjulia/CrossInk), a firmware for the XTEINK X4 microcontroller reader.
Pocket OS runs on the XTEINK S4 (Android 11), so features are mapped to what makes sense on Android.

Status key:
- **COMPLETE**: built and checked in code or a browser test. **Nothing here has been tested on a physical S4 yet.**
- **PARTIAL**: works, with the gap stated.
- **NOT IMPLEMENTED**: not in this build.
- **NOT APPLICABLE**: tied to CrossInk's hardware or firmware and has no meaning on Android.
- **EXISTING**: already provided by another Pocket OS module and reused, not rebuilt.

## KOReader integration (priority)

| Feature | Status | Notes |
|---|---|---|
| Discover KOReader data folder | COMPLETE | `/sdcard/koreader` and other known roots, via All-files access. Reads `settings.lua` for sidecar mode and KOSync account. |
| Read KOReader progress (sidecar) | COMPLETE | `last_xpointer` + `percent_finished`, all three sidecar locations (doc/dir/hash), newest wins as in KOReader. |
| Write progress back to sidecar | COMPLETE | Backup, refuse if changed since read, `.old` copy, atomic write, read-back verify. |
| Reading status (reading/complete) | COMPLETE | `summary.status`, `summary.modified`. "Mark finished" in the reader menu. |
| History (`history.lua`) read + write | COMPLETE | Book moved to top on close. Refuses if the file can't be parsed. |
| Statistics into `statistics.sqlite3` | COMPLETE | Page views (5–120 s rule) inserted in one transaction, `INSERT OR IGNORE`, totals recomputed. Schema must be 20221111 or write is refused. |
| No double counting | COMPLETE | Unique key `(id_book, page, start_time)`, outbox rows flagged once exported; Insights merges only unexported rows. |
| Highlights / notes / bookmarks both ways | COMPLETE | Merged by datetime key, deletions tracked as tombstones, later `datetime_updated` wins. |
| Conflict handling | COMPLETE | Policy: Newest wins (default), KOReader, Pocket. Reader opens at the winner. |
| Backups + restore | COMPLETE | Daily snapshot before first write, 6 kept, sha256 manifest, restore saves current files first. |
| Diagnostics log | COMPLETE | Pocket Settings → Pocket Reader & KOReader sync → Sync log. |
| Manual "Refresh KOReader data" | COMPLETE | Same screen. Also runs on Home refresh (throttled) and on book close. |
| KOReader position precision | PARTIAL | xpointers follow crengine's format and round-trip in tests, but crengine's own text normalisation can differ on unusual markup. KOReader may land a few words off; percent is always written as fallback. |
| TXT books in KOReader | PARTIAL | Progress synced as percent only (KOReader TXT positions are not xpointers). |
| Write while KOReader is open | PARTIAL | Files are safe (atomic + change check), but an open KOReader keeps its in-memory copy and may overwrite on its own close. Close KOReader before switching. |
| Storage Access Framework only (no All-files) | BLOCKED | SAF can't open SQLite in place or rename atomically. Write-back needs All-files access, which Pocket OS already requests. |

## KOSync

| Feature | Status | Notes |
|---|---|---|
| Register / sign in | COMPLETE | Standard KOSync API, md5 key. |
| Import KOReader's KOSync account | COMPLETE | From `settings.lua` `kosync` block. |
| Push / pull progress | COMPLETE | Auto on open/close when enabled, queued when offline. |
| Document matching binary / filename | COMPLETE | Same as KOReader's "checksum method". |
| Local before remote | COMPLETE | Local files resolved first; remote only replaces if newer (per policy). |

## Library and formats

| Feature | Status | Notes |
|---|---|---|
| Library browsing, covers, recent | EXISTING | My Library + Home carousel (Pocket OS Data Hub). |
| EPUB 2 / EPUB 3 | COMPLETE | OPF spine, nav and NCX TOC, series, embedded fonts (IDPF + Adobe obfuscation). |
| TXT | COMPLETE | Split into sections, headings detected. |
| Malformed XHTML | COMPLETE | Falls back to HTML parsing for that chapter. |
| Pocket Reader as default app | COMPLETE | Listed first under Reading app; other readers still selectable. |
| XTC / XTCH (CrossInk native) | NOT APPLICABLE | Pre-rendered firmware format; KOReader can't use it either. |
| PDF, CBZ, FB2, MOBI | NOT IMPLEMENTED | Keep KOReader as the reading app for these. |

## Reading interface and typography

| Feature | Status | Notes |
|---|---|---|
| Paged layout tuned for 480×800 | COMPLETE | CSS-column paging, no scroll animation. |
| Tap zones, page keys, volume keys | COMPLETE | Top = menu, top-right = bookmark, bottom = Aa, left/right pages. Hold page key = chapter jump. Tap-to-turn can be switched off. |
| Full-screen reading | COMPLETE | System status and navigation bars hidden. |
| Pinch to resize text | COMPLETE | |
| Kindle-style menu and Aa panel | COMPLETE | Icon toolbar, position slider, tabbed Aa panel with live page, quick styles. |
| First-run guide + in-app guide | COMPLETE | |
| Status bars (top/bottom, configurable) | COMPLETE | Tap to cycle, hold to customise or hide. Title, chapter, clock, battery, page, book page, percent, time left. |
| Font size, family, weight, darkness | COMPLETE | |
| Line height, margins, alignment, paragraph spacing, indents | COMPLETE | |
| Word spacing −4..+4, letter spacing −5..+5 | COMPLETE | |
| Hyphenation | COMPLETE | WebView `hyphens:auto`; depends on the system's hyphenation data for the book's language. |
| Publisher styles on/off | COMPLETE | |
| User fonts (TTF/OTF) | COMPLETE | From `Fonts/`, `Pocket OS/Fonts`, `koreader/fonts`. **No fonts bundled** (licence safety). |
| Image modes (gray / b&w / placeholder / hide) | COMPLETE | |
| Dark theme | COMPLETE | |
| Orientation | COMPLETE | Portrait, landscape, reverse. |
| Per-book settings | COMPLETE | Scope switch in the Font/Layout sheets. |
| Full-refresh every N pages | PARTIAL | Black flash; real panel waveform control isn't exposed to apps on the S4. |

## Reading aids (CrossInk)

| Feature | Status |
|---|---|
| Focus Reading (bold first half) | COMPLETE |
| Bionic fixation levels | COMPLETE |
| Guide Dots | COMPLETE |
| Ruled lines (light/medium/dark) | COMPLETE |

All aids are invisible to position tracking (tested: 0 failures over 3,484 positions).

## Annotations, clippings, dictionary

| Feature | Status | Notes |
|---|---|---|
| Highlights, notes, bookmarks | COMPLETE | Custom selection menu: Highlight, Note, Look up, Copy. |
| `My Clippings.txt` | COMPLETE | Appended in Kindle/CrossInk format at `Pocket OS/My Clippings.txt`. |
| Markdown export per book | COMPLETE | `Pocket OS/Clippings/<title>.md`. |
| Clippings browser | COMPLETE | Searchable list across books. |
| StarDict dictionaries | COMPLETE | `.ifo/.idx(.gz)/.dict(.dz)`, from `Dictionaries/`, `Pocket OS/Dictionaries`, `koreader/data/dict`. None bundled. |
| External dictionary app fallback | COMPLETE | |
| Lookup history | COMPLETE | |
| Find in book | COMPLETE | |
| Footnotes / internal links | COMPLETE | |

## Statistics and Insights

| Feature | Status | Notes |
|---|---|---|
| Reading stats tracked by Pocket Reader | COMPLETE | |
| Insights (Today / Stats / Calendar / Books) | COMPLETE | KOReader DB + Pocket rows not yet exported, de-duplicated. |
| Weekly recap | PARTIAL | Counts Pocket sessions only after they are written to KOReader's DB (normally within a minute). |
| CSV export | COMPLETE | |

## Transfer, sleep screen, plugins

| Feature | Status | Notes |
|---|---|---|
| Wi-Fi file transfer | EXISTING | Pocket Hub (Companion Web). |
| Sleep screen with cover | EXISTING | Pocket Wallpaper. |
| OPDS catalogues | NOT IMPLEMENTED | Planned next. |
| Calibre wireless / WebDAV | NOT IMPLEMENTED | |
| CrossInk sync server | NOT APPLICABLE | Replaced by KOSync + local KOReader integration. |
| Plugins | PARTIAL | Data packs only (fonts, dictionaries). No downloaded code is ever executed, by design. |
| OTA firmware, battery calibration, button remap UI | NOT APPLICABLE | Firmware-level on CrossInk; handled by Android/S4. |
