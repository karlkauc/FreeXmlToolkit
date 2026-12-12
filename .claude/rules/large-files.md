---
paths:
  - "src/**/service/largefile/**"
  - "src/**/LargeFile*"
  - "src/**/EditorFileSync*"
  - "src/**/cli/Validate*"
  - "docs/guides/edit-xml/large-files.md"
---

# Large File Viewer

`service/largefile/`: `LargeFileIndex` (sparse row index, every 1024th row's offset; rows ≤ 4 KB, read
from disk on demand; UTF-8/single-byte only), `LargeXmlStructure` (byte-level scanner: children of one
element a page at a time from a `Cursor` (offset + same-name counters), byte ranges incl. `contentStart`,
sibling `index`, XPaths, fields; `pageIndex` (page cursors + total), `resolve(path)` / `pathAt(offset)` →
`Step`s with the page cursor that lists each, `firstOffsetOf(namePath)`, `forEachChild` with a value limit),
`LargeXmlWindow` (a run of consecutive children ≤ 20 MB as a document of its own: parent's start tag + the
ancestors' xmlns, `patch(edited)` strips the wrapper, refuses changed parent attributes, char refs for
unencodable chars), `LargeFilePatcher` (byte-range splice into a temp file next to it + atomic replace, refuses
when size/mtime changed), `LargeXmlStatistics` (one pass, per name path; per-parent min/max from contiguous runs,
no per-element maps; on `largefile.threads` threads as `Part`s between checkpoints (started with the open names, runs split
into head/through/tail and joined by the `Merger` in file order, child order as neighbour pairs checked against the
merged first appearance, `LargeValueProfile.merge`); one thread = one part, same code) - kept in the cache by `LargeStatisticsCache` (section `statistics`, files ≥ 64 MB; profiled ones serve both kinds), `LargeRecordExport` (CSV / SXSSF XLSX in `FxtExcelTheme`, two passes),
`LargeFileValidation` (streaming XSD/well-formedness via `XercesXmlValidationService.validateStream`). `LargeFileIndexCache` (row index + checkpoints per file
fingerprint in `~/.freeXmlToolkit/cache/largefile/`, LRU, setting `largefile.indexCache.maxMb`), `LargeXmlCheckpoints`
(open-element stack every 64 MB → `pathAt`/`resolve`/totals without reading from the start; also the end of every
element open at a checkpoint, so `scanChildren` skips such a child instead of reading it - a child is otherwise only
reported at its end tag, which made expanding a root around one 20-GB wrapper read the whole file; `patched` follows an
edit), `LargeFileJournal` + `LargeFilePatcher.applyInPlace` (same-length writes, old bytes journaled first, Restore
offered on open; `LargeXmlWindow.inPlacePatchFor` pads only element-only parents; `LargeFileIndex.patched` rescans
just the rows around a change), `LargeFileIndex.search(SearchOptions)` (units of 256 blocks on `largefile.threads`
threads, hits in file order in batches, count / byte range, `LargeSearchScope` = names / attribute values / text, each row classified on its own) and `nextHit`, `LargeRecordFilter` (conditions or XPath
per record via Saxon, `run` lists + counts + cursors - on `largefile.threads` threads in parts between checkpoint anchors, merged in file order; `XPathFilter` keeps a builder/selector per thread, `extract` writes matches byte for byte; UI
`LargeRecordFilterBar` in the Structure tab). Rows: the ListView shows a window of `rowWindow` rows from `base`,
`LargeFileScrollRail` covers the whole file. Alt+←/→ walks `Place`s (Text row or Structure element start; remembered before long row jumps, Show in
Text/Structure, Go to XPath / child # via `Host.beforeJump`, and when leaving the Text or Structure tab). UI
`controls/shell/editor/LargeFileView` (Text | Problems | Structure | Graphic | Statistics; `ListView` over
`RowNumbers`, a list that stores nothing — a standalone `VirtualFlow` rendered no cells; jobs via
`background(label, Job, done, failed)` with one shared progress bar; `DiskStamp` polled every 2 s while focused →
changed bar + Reload) with the panes `LargeFileStructurePane` (tree + records, pages identity-keyed by `Node`,
Go to XPath / child #, export), `LargeFileWindowPane` (an `XmlGridView` over the window's `XmlEditorContext`,
undo/redo, Apply/Discard) and `LargeFileStatisticsPane`. Apply = `applyWindow`: minimal replacement (unchanged
records keep their bytes), in place when it fits else a copy, follow index + checkpoints (`patched`, re-index only
when that fails), show the same `WindowSpec` again (its start cursor stays valid: bytes before the window are
unchanged). Unapplied edits ask on window switch / reload / tab close (`confirmClose`, `setCloser`) and on exit
(`EditorFileSync.confirmExit` → `confirmDiscard`); test hook `LargeFileView.pendingAnswer`. Opened by
`EditorHost.openLargeFileViewer`, offered by `EditorFileSync` for files ≥ 50 MB / too large. `fxt-cli validate`
streams XML files ≥ 64 MB. `fxt-cli query --records PATH` = `LargeRecordQuery` (index + checkpoints from/into the
user cache, XPath condition per child via `LargeRecordFilter` with `STREAM`, matches copied byte for byte). Docs: `docs/guides/edit-xml/large-files.md`.

Telemetry: every `background(action, label, …)` job names a fixed action word (never the label - it holds file and
element names); `LargeViewerJobs` sends `large_viewer_job` (paging jobs only when ≥ 2 s or failed) and one
`large_viewer_summary` at `close()`. A new job needs its word in `UsageEvents.LARGE_VIEWER_ACTIONS` and in
`docs/administer/privacy-telemetry.md`. `background` catches `Throwable`: an `OutOfMemoryError` in a job ends the
progress, is shown (`LargeFileView.out-of-memory`) and reported (`where=large_viewer`). Test: `LargeFileViewTelemetryTest`.
