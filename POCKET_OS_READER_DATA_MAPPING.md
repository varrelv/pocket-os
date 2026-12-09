# Pocket OS Reader: KOReader data mapping

Every KOReader data source Pocket OS Reader touches, what it reads, what it writes, and where compatibility stops.
Formats were taken from KOReader's own source (frontend/docsettings.lua, readhistory.lua, dump.lua, luasettings.lua,
plugins/statistics.koplugin, plugins/kosync.koplugin, crengine lvtinydom.cpp), not guessed. Nothing here has been
checked against the KOReader build installed on your S4 yet; see "Unverified" at the end.

## Where KOReader keeps its data on Android

KOReader for Android uses a data folder in shared storage, normally `/sdcard/koreader`. Pocket OS finds it by
looking for the files KOReader really writes (`settings.lua`, `history.lua`, `settings/statistics.sqlite3`,
`docsettings/`) under every storage root, then one level deeper. It needs Android's "All files access", which
Pocket OS already asks for. Nothing in KOReader's app-private storage (`/data/data/org.koreader.launcher`) is used:
Android does not allow it, and Pocket OS does not need it.

## Sources

| # | KOReader file | Format | Authoritative for | Pocket reads | Pocket writes | Safe to modify externally? |
|---|---|---|---|---|---|---|
| 1 | `<book>.sdr/metadata.<ext>.lua` (or `koreader/docsettings/<path>.sdr/…`, or `koreader/hashdocsettings/xx/<md5>.sdr/…`, per `document_metadata_folder`) | Lua table, written by `dump()` with ordered keys, header `-- <path>` + `return {…}` | Per-book position, percent, status, annotations, per-book settings | `last_xpointer`, `percent_finished`, `summary.status`, `annotations`, `partial_md5_checksum` | `last_xpointer`, `percent_finished`, `summary.status/modified`, `partial_md5_checksum` (only if missing), `annotations` + `annotations_externally_modified = true`, `doc_path`, and Pocket's own `pocketos = {xpointer, percent, written}` | Yes, when the book is not open in KOReader. KOReader reads the sidecar when it opens a book and writes it back on close/suspend, so a book open in KOReader at the same time can overwrite Pocket's write (see conflicts). |
| 2 | `<book>.sdr/metadata.<ext>.lua.old` | same | KOReader's own previous version | Used as a candidate when the main file is missing or broken, exactly like KOReader | Refreshed with the previous content before Pocket writes, only when that content is older than 60 s (KOReader's rule) | Yes |
| 3 | `koreader/history.lua` | Lua array `{ {file=, time=}, … }`, newest first | Reading history, "Open last document" | Every entry | Moves the book just read to the top with the session time; all other entries kept byte-for-byte in order | Yes. KOReader reloads it whenever its modification time is newer than its last read (`ReadHistory:_read`). |
| 4 | `koreader/settings/statistics.sqlite3` | SQLite, WAL on Android, `PRAGMA user_version = 20221111` | Reading time, page views, per-book totals, calendar | Everything, from a snapshot copy (never the live file) | `book` row (only when KOReader has none for this file), `page_stat_data` rows, `book.total_read_time/total_read_pages/last_open` | Yes with care: KOReader opens and closes the database per operation. Pocket refuses any schema other than 20221111, keeps WAL mode, never adds Android's `android_metadata` table, uses one transaction with a busy timeout, and leaves rows queued if the database is busy. |
| 5 | `koreader/settings.lua` | Lua table | Global KOReader settings | `document_metadata_folder`, `kosync` (server, username, userkey = md5(password), checksum method) | Never | No. KOReader keeps it in memory and rewrites it on exit; external edits would be lost or fight KOReader. |
| 6 | `koreader/data/dict/*.ifo/.idx/.dict(.dz)` | StarDict | Offline dictionaries | Lookups | Never | n/a |
| 7 | `koreader/fonts/*.ttf/otf` | Fonts | User fonts | Listed as reader fonts | Never | n/a |
| 8 | KOSync server | HTTP JSON (`/users/auth`, `/syncs/progress`) | Cross-device position | `progress`, `percentage`, `device`, `timestamp` | `document`, `progress` (xpointer), `percentage`, `device = "Pocket OS"`, `device_id` | n/a |

## Field mapping

### Reading position

| Pocket OS (`pocket_reader.db` › `progress`) | KOReader | Notes |
|---|---|---|
| `xpointer` | `last_xpointer` | crengine xpointer `/body/DocFragment[N]/body/…/text()[k].offset`. N = spine position (1-based). Element steps carry `[n]` only when the parent has several of that name (`toStringV1/V2`); Pocket accepts both styles when reading. Offsets count Unicode code points with whitespace runs collapsed. |
| `percent` | `percent_finished` | Book fraction by uncompressed spine size. KOReader's value is page-based in its own layout, so the two can differ by a little for the same spot; the xpointer is what positions the page. |
| `finished` | `summary.status = "complete"` | "Mark as finished" in Pocket sets it. |
| `updated` | sidecar file mtime / `pocketos.written` | Used for newest-wins conflict decisions. |
| `source` | — | `pocket`, `koreader` or `kosync`: where the stored position came from. |
| TXT books | `percent_finished` only | KOReader's crengine DOM for TXT differs from Pocket's paragraphs, so no xpointer is written for TXT. |

### Book identity

| Pocket | KOReader | Notes |
|---|---|---|
| `md5` (key of every Pocket table) | `partial_md5_checksum` (sidecar), `book.md5` (statistics), KOSync `document` | KOReader's `util.partialMD5`: md5 over 1 KiB samples at offsets 0, 1024, 4096 … 1024·4¹⁰. A renamed or moved file keeps its identity. |
| file path | `history.lua` `file`, `doc_path`, sidecar location | Paths are only used to find files, never to decide identity. |

### Statistics

| Pocket (`page_stats`) | KOReader (`page_stat_data`) | Notes |
|---|---|---|
| `md5` | `id_book` via `book.md5` | Existing KOReader row used when present (title match preferred, then newest `last_open`). Otherwise a new `book` row with the same columns KOReader fills (`title`, `authors` joined with newline or `N/A`, `series = N/A`, `language`, `md5`, `pages`). |
| `page` | `page` | Page number in Pocket's layout for that session. |
| `total_pages` | `total_pages` | Pocket's estimated page count. KOReader's `page_stat` view rescales every row to the book's current page count, which is exactly how KOReader itself survives font-size changes. |
| `start_time`, `duration` | `start_time`, `duration` | Unix seconds. Page views under 5 s are dropped and longer ones capped at 120 s, KOReader's defaults. |
| `exported` | — | 0 = still only in Pocket; 1 = committed into KOReader. `UNIQUE(id_book, page, start_time)` + `INSERT OR IGNORE` makes a retried write harmless. |

### Annotations

| Pocket (`annotations.json`) | KOReader `annotations[i]` | Notes |
|---|---|---|
| `datetime` | `datetime` | Identity of an item on both sides ("YYYY-MM-DD HH:MM:SS"). |
| `pos0`, `pos1`, `page` | same | Highlights: xpointers of start and end. Bookmarks: `page` only. |
| `text`, `note`, `chapter`, `drawer`, `color`, `pageno`, `datetime_updated` | same | Pocket writes `drawer = "lighten"`, `color = "gray"` by default; KOReader recomputes `pageno` and sorting when it sees `annotations_externally_modified`. |
| Any other key KOReader stored (`pboxes`, `ext`, `pageref`, `text_edited`, …) | kept | Merge never drops unknown keys. |
| Deleted in Pocket | removed from the sidecar | Pocket keeps a tombstone so an older sidecar copy cannot bring it back. Items deleted in KOReader disappear from Pocket at the next merge unless Pocket edited them later. |

## Order of operations on a write

1. Discover the data folder; refuse if missing or read-only.
2. Verified backup of every file about to change, once per day (`Pocket OS/KOReader backups/<date>/`, sha-256 or `quick_check`, newest 6 kept). If the backup fails, nothing is written.
3. Re-read the file; if it changed since Pocket read it, the write is skipped and retried later (merge on next sync).
4. Write to `.<name>.pocket-tmp` in the same folder, fsync, rename over the original. Temp files left by an interrupted write are deleted on the next sync; the original is never half-written.
5. Re-read and parse what was written.
6. Log the result in the sync log (Settings › Pocket Reader & KOReader sync › KOReader data › Sync log).

## Compatibility limits (honest list)

- **Position precision.** Pocket renders with Chromium, KOReader with crengine. Element paths match for well-formed EPUB markup; whitespace-only text nodes and text offsets are mapped by crengine's rules as far as they are documented. Expect the same paragraph, occasionally a few characters off. Pocket converts on every read, so nothing accumulates.
- **Book open in both apps.** If a book stays open in KOReader in the background while you read it in Pocket, KOReader writes its own position when it closes that book. Pocket detects this on the next open (the sidecar no longer holds the position Pocket wrote) and applies the conflict rule; nothing is merged blindly.
- **Statistics pages.** Page numbers differ between the apps for the same text; KOReader's view rescales them by `total_pages`, so time is exact and pages are proportional.
- **Historical data.** Pocket imports nothing it would have to invent: Insights reads KOReader's page records as they are. Books KOReader only knows as totals show those totals.
- **settings.lua** is never written, so KOReader's "last file" for the start screen is not changed by Pocket (history.lua is).
- **KOReader schema changes.** A statistics schema other than 20221111 makes Pocket read-only for statistics until it is updated; sessions stay queued and still count in Insights.

## Unverified (needs your S4)

- That the S4's KOReader keeps its data in `/sdcard/koreader` (earlier builds found `history.lua` there, so this is likely).
- That KOReader picks up Pocket's sidecar position, history entry and statistics rows exactly as described (all three follow KOReader's own code paths, but no device test has been run).
- xpointer agreement on your real books.
