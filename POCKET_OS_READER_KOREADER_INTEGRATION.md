# Pocket OS Reader: KOReader integration and setup

## What it does (honestly)

Pocket Reader reads **and writes** KOReader's own files on the S4. It does not depend on exports.

| Data | Read | Write |
|---|---|---|
| Progress (`last_xpointer`, `percent_finished`) | yes | yes |
| Status (reading / complete) | yes | yes |
| Highlights, notes, bookmarks | yes | yes (merged) |
| History (`history.lua`) | yes | yes (book to top) |
| Reading statistics (`statistics.sqlite3`) | yes (Insights) | yes (page views) |
| KOSync progress | yes | yes |

Field-level detail: `POCKET_OS_READER_DATA_MAPPING.md`.

**Not yet verified on the S4.** All logic is unit- and browser-tested against KOReader's documented formats, not against a live KOReader install.

## Storage access

- Needs **All-files access** (already requested by Pocket OS). With it, `/sdcard/koreader` is read and written in place.
- With only folder access through the Storage Access Framework, KOReader data can't be written safely (no in-place SQLite, no atomic rename). Pocket Reader then reads only and the status screen shows "Access: read only".
- KOReader must use shared storage (default on Android: `/sdcard/koreader`). If KOReader was installed with a private data folder, Android 11 blocks access and the status screen shows "not found".

## KOReader setup

1. Open KOReader once so it creates `/sdcard/koreader`.
2. Optional, recommended: in KOReader, **Settings → Document → Book metadata location**. Any of the three works (book folder, `docsettings`, hash); Pocket Reader follows whichever is set.
3. Turn on KOReader's **Reading statistics** plugin if you want statistics shared.
4. **Close KOReader fully** before reading the same book in Pocket Reader, and vice versa. An open KOReader keeps its own copy in memory and may save over newer data when it closes.

## Pocket OS setup

1. Pocket Settings → **Reading app** → choose **Pocket Reader** (default if none chosen).
2. Pocket Settings → **Pocket Reader & KOReader sync**:
   - Check the status line (data folder found, writable, sidecar mode, statistics schema).
   - Toggles for progress, annotations, history, statistics (all on).
   - **When both apps moved the position**: Newest wins (default), KOReader, Pocket.
   - **Refresh KOReader data now** runs a sync immediately.
   - **Back up now**, **Restore…**, **Sync log**.

## When sync runs

- Opening a book: reads sidecar (and KOSync if on) to pick the start position.
- Closing a book or leaving the app: writes progress, annotations, history, statistics.
- Home refresh: retries anything queued, at most once a minute.
- Manual refresh button.

## KOSync setup

1. Pocket Reader & KOReader sync → **KOSync**.
2. Either **Use KOReader's account** (copies server, user and key from KOReader's settings) or enter server, username and password and tap **Sign in** / **Register**. Default server: `https://sync.koreader.rocks`.
3. Set **Document matching** to the same method as in KOReader (Binary is KOReader's default).
4. Turn on **Sync automatically when opening and closing books**. Offline changes wait in a queue.

Local KOReader files are always checked first; KOSync only moves the position if it's newer under the chosen policy.

## Backups and recovery

- First write of each day creates `Pocket OS/KOReader backups/<date-time>/` with `history.lua`, `settings/statistics.sqlite3` and changed sidecars, plus a checksum manifest. The latest 6 are kept.
- Restore copies a snapshot back after saving the current files as a new snapshot.
- Each sidecar write also leaves KOReader's usual `.old` file.

## Troubleshooting

- "Refused: changed since read": KOReader wrote at the same time. It retries on the next sync.
- "Statistics schema not supported": your KOReader version uses a different stats schema; Pocket Reader stops writing stats and keeps them local.
- Position slightly off in KOReader: the percent is still correct; open the book once in KOReader and it settles. Please report the book.
- Log: Pocket Reader & KOReader sync → Sync log.
