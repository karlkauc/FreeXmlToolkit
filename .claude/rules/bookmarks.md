---
paths:
  - "src/**/service/bookmarks/**"
  - "src/**/EditorBookmarks*"
  - "src/**/Bookmark*"
  - "src/**/LineShiftTracker*"
  - "src/**/ScrollMarkerStrip*"
  - "src/**/QueryEditorView*"
  - "src/main/resources/pages/panels/BookmarksPanel.fxml"
  - "docs/guides/edit-xml/bookmarks.md"
---

# Line bookmarks

`service/bookmarks/`: `Bookmark` (line, name, number 1–9, trimmed `lineText` ≤ 200, `orphaned`), `BookmarkAnchor`
(re-anchoring by line text ±50 lines, nearest wins, else orphaned), `BookmarkService` (key = absolute normalized path or
`untitled:<id>` (memory only, `renamePath` on first save, `copyPath` on Save As without numbers); numbers unique app-wide;
`shiftLines(LineShift)` - a deleted line moves the bookmark to the edit's line, duplicates merge; JSON
`~/.freeXmlToolkit/bookmarks.json`, debounced 500 ms + shutdown hook; listeners get the key, `null` = several).
Editor: `controls/shell/editor/EditorBookmarks` (per tab: gutter contributor `"bookmarks"` = `BookmarkGutter`
(MOUSE_PRESSED toggles, context menu), `LineShiftTracker` (shared with the breakpoints; `offsetToPosition`, whole-text
replacements ignored), scroll-bar markers `controls/shared/ScrollMarkerStrip` via `EditorTab.scrollMarkers`, editor
context menu "Bookmark ▸"; `textLoaded` re-anchors on open/reload, `saved` refreshes line texts, `followPath` on Save As;
test hooks `EditorHost.setBookmarkPrompts`). `QueryEditorView` has an extra gutter now (so breakpoints show on XQuery too).
Shell: Ctrl+F2 / Ctrl+Shift+F2 / F2 + Shift+F2 (only with the text editor focused) / Ctrl(+Shift)+1…9 in
`UnifiedShellView.handleShortcut`, Edit → Bookmarks submenu, activity `bookmarks` → `BookmarksPanel` (FXML). Docs:
`docs/guides/edit-xml/bookmarks.md`.
Large File Viewer: `Bookmark.filePosition` (byte offset + 1, 0 = editor bookmark; missing in old JSON = 0; `line`
clamped to int) via `toggleAtOffset` / `setNumberAtOffset` / `shiftOffsets` (after Apply); `EditorBookmarks.openAt`
opens such a bookmark in the viewer (`LargeFileView.showOffset`, pending until indexed). Keys in `LargeFileView.onKey`
(the shell's handlers only serve `EditorTab`s, so they pass through).
