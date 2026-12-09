# Pocket OS Reader: architecture

Pocket Reader is a module inside Pocket OS. The launcher, Home, Library, Hub, Insights and other existing modules were not rewritten; they gained a few small hooks.

## Packages

```
pocket/reader/        the reading app
  ReaderActivity      WebView page engine host, menus, keys, annotations, stats capture
  BookDoc             EpubDoc (OPF, spine, TOC, fonts) and TxtDoc
  ReaderSettings      global + per-book settings, user font discovery
  ReaderDb            pocket_reader.db: progress, page_stats outbox, annotations,
                      deleted_annotations, book_prefs, dict_history, kosync_queue
  Dictionaries        StarDict + dictzip reader
  ClippingsActivity   all highlights
  ReaderSettingsActivity  defaults, KOReader data, KOSync, dictionaries, stats
  ReaderUi            small plain-View helpers
assets/reader/reader.js   pagination, xpointers, aids, highlight overlay, find

pocket/koreader/      the KOReader bridge (no UI)
  KoDiscovery         find data folder, read settings.lua, partial MD5
  KoLua               Lua table parser + KOReader-compatible writer
  KoSidecar           book.sdr/metadata.*.lua read/write
  KoHistory           history.lua read/touch
  KoStatsWriter       statistics.sqlite3 writer
  KoBackup / KoFiles / KoLog   snapshots, atomic writes, diagnostics log
  KoSyncClient        KOSync HTTP client
  KoreaderSync        single entry point used by everything else
```

## Rendering

1. `EpubDoc` reads the zip; chapters are served to a WebView from `https://book.pocket/` through `shouldInterceptRequest`. Nothing is unpacked to disk.
2. `reader.js` lays each chapter out with CSS columns (one column = one screen) and reports pages, positions and taps through a JS bridge.
3. Positions are kept as crengine-style xpointers (`/body/DocFragment[N]/body/...text().off`), so they mean the same thing to KOReader.
4. Highlights are drawn on an overlay; the book's DOM is not changed. Reading-aid wrappers are skipped when computing xpointers.

## Data flow

```
reading ──► ReaderDb (local, instant)
              │  on close / page threshold / Home refresh (≥60 s apart)
              ▼
        KoreaderSync.flushBook / syncPendingNow
              ├─ backup (once a day) ──► Pocket OS/KOReader backups/
              ├─ sidecar  (progress, status, annotations)
              ├─ history.lua (book to top)
              ├─ statistics.sqlite3 (outbox rows → exported=1)
              └─ KOSync queue (if enabled)
open book ◄── KoreaderSync.startPosition: Pocket vs sidecar vs KOSync, by policy
Insights  ◄── KoStats: KOReader DB snapshot + unexported Pocket rows
```

## Safety rules in code

- Every write is preceded by a backup snapshot (daily) and re-reads the file's mtime; if it changed since it was read, the write is refused and retried later.
- Lua files: `.old` copy, temp file, fsync, rename, read back and parse.
- SQLite: opened without Android's `android_metadata` table and in the file's own journal mode; single transaction; schema version checked first.
- Failures never block reading; they go to the log and the queue.

## Hooks into existing Pocket OS code

- `ReaderApps`: new kind `POCKET`, default reading app when none was chosen.
- `PocketBooks`: opens through Pocket Reader when it is the default.
- `PocketStore.refresh`: calls `KoreaderSync.syncIfDue`.
- `PocketSettingsActivity`: entry "Pocket Reader & KOReader sync".
- `KoStats`: merges unexported Pocket rows.
- CI: branch pushes build and test without publishing; only `main` publishes a release.
