# Pocket OS Reader: test report (0.7-pocket.18)

**Physical S4 testing: not performed.** Everything below ran in a cloud container. The owner's S4 run is the next step.

## Automated, passed

| Area | How | Result |
|---|---|---|
| Kotlin compile of reader + KOReader bridge | Local JVM harness (Kotlin 2.1.20, Android 16 stubs) | Pass |
| Lua write/parse round trip, escapes, number format | `KoreaderFormatsTest` | Pass |
| Annotation merge (tombstones, newest update wins) | `KoreaderFormatsTest` | Pass |
| `history.lua` read + touch | `KoreaderFormatsTest` | Pass |
| Partial MD5 (KOReader algorithm) | `KoreaderFormatsTest` | Pass |
| Sidecar location rules (doc/dir/hash, newest wins) | `KoreaderFormatsTest` | Pass |
| Dictzip random access, path resolution | `KoreaderFormatsTest` | Pass |
| Pagination at 480×760 | `reader.js` in Chromium (Playwright) | Pass, 10 pages on test chapter |
| xpointer round trip | Chromium, 552 positions | Pass |
| Reading aids don't move positions | Chromium, 3,484 positions | 0 failures |
| Highlight overlay, page lookup, chapter edge events | Chromium | Pass |
| Malformed XHTML | Chromium | Engine loads; app reloads chapter as HTML |
| Full APK build | GitHub Actions on the work branch | See CI run linked in the handover message |

## Not tested yet (needs the S4)

1. Install over 0.6-pocket.17 keeps data (same signing key).
2. Open an EPUB from Home and Library; page keys, tap zones, status bars, refresh flash.
3. KOReader round trip: read in Pocket, close, open in KOReader at the same place; and the reverse.
4. Highlights made in each app appear in the other.
5. KOReader's statistics show Pocket sessions once, not twice.
6. `history.lua` order after closing a Pocket book.
7. Backup folder created, restore works.
8. KOSync push/pull with KOReader on another device.
9. WebView performance and memory on the S4 (armeabi-v7a) with large EPUBs.
10. StarDict lookup with KOReader's dictionaries.

## Known limitations

- Positions in KOReader can land a few words off on unusual markup; percent is always correct.
- TXT positions sync as percent only.
- KOReader open at the same time may overwrite on its close. Close one app before using the other.
- Write-back needs All-files access; SAF-only is read-only.
- Weekly recap counts Pocket sessions after they're written to KOReader (normally within a minute).
- Full-refresh is a black flash, not a panel waveform command.
- OPDS, Calibre, WebDAV, PDF/CBZ/FB2/MOBI not included.
