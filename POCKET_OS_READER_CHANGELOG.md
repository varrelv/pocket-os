# Pocket OS Reader: changelog

## 0.7-pocket.19 (December 2026), reader UX

### Added
- Full-screen reading: Android's status and navigation bars are hidden in the reader.
- Tap map: top edge = menu, top-right corner = bookmark, bottom edge = Aa, left third = back, rest = next.
- Kindle-style menu: icon toolbar (Close, Contents, Search, Aa, Bookmark, More) and a bottom panel with a position slider and chapter jumps.
- One **Aa** panel with icon tabs (Font, Layout, Aids, Display). The page stays visible above it, so changes show live. Quick styles: Compact, Standard, Large, Easy read.
- Pinch to resize text.
- Tap-to-turn on/off (keys only), from Aa › Display or Menu › More.
- Status bars: tap to cycle what they show, hold to customise or hide; separate show/hide per bar.
- First-run tap guide (3 steps) and an in-app Reader guide; also in Pocket Settings › Pocket Reader.
- Line icons drawn in code (no icon assets to license).
- `POCKET_OS_READER_USER_GUIDE.md`.

### Changed
- Default top bar now includes battery, since the system bar is hidden.
- Centre tap turns the page instead of opening the menu.

## 0.7-pocket.18 (December 2026), first Pocket Reader build

### Added
- **Pocket Reader**, a built-in EPUB 2/3 and TXT reader tuned for the S4 (480×800, page keys, e-ink friendly paging). It is the default reading app when none was chosen; KOReader and other apps stay selectable.
- **Two-way KOReader integration** on KOReader's real files: progress and status (sidecar), highlights/notes/bookmarks (merged), `history.lua`, and page statistics written into `statistics.sqlite3` without double counting.
- Conflict policy, daily verified backups with restore, atomic writes with change detection, and a sync log.
- **KOSync** client: sign in, register, reuse KOReader's account, push/pull with offline queue.
- CrossInk-style typography and aids: word/letter spacing, weight, darkness, alignment, paragraph spacing, publisher styles, image modes, Focus Reading, Bionic fixation, Guide Dots, ruled lines, per-book settings, configurable status bars and tap zones.
- Highlights, notes, bookmarks, `My Clippings.txt`, Markdown export, clippings browser, find in book, footnotes.
- Offline StarDict dictionaries (including KOReader's) with external-app fallback and lookup history.
- User fonts from `Fonts/`, `Pocket OS/Fonts` and `koreader/fonts`. No fonts bundled.
- Insights now include Pocket Reader sessions that haven't been written to KOReader yet.

### Changed
- Pocket Settings: new entry "Pocket Reader & KOReader sync".
- CI: branch pushes build and test only; releases are published from `main`.

### Not in this build
- OPDS, Calibre wireless, WebDAV, PDF/CBZ/FB2/MOBI. See the feature matrix.
- Not yet tested on a physical S4.
