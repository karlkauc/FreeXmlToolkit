# Split editor (editor groups) and XSLT Workbench

`controls/shell/editor/EditorGroups` (package-private, owned by `EditorHost.groups`): up to three editor groups
(each its own `TabPane`, styled by `EditorHost.setUpTabPane`) plus panel zones (`EditorPanelZone`, FXML
`panels/EditorPanelZone.fxml`) after them. One zone is shown directly (no `SplitPane`, so tab content is in the
scene at once); several go into a `SplitPane` (`fxt-editor-groups`, divider positions per orientation + zone
count in `editor.split.dividers.<h|v><n>`). `EditorLayout` = `SINGLE / TWO_COLUMNS / THREE_COLUMNS / TWO_ROWS`
(groups + orientation; panel zones not counted).

**Rule: never touch a group's `TabPane`.** The host and its collaborators use `allTabs()` (all groups in order,
read-only, live), `selectedTab()` (selected tab of the active group), `selectTab(tab)` (selects in its own group
and activates it), `isActiveTab(tab)` (replaces `tab.isSelected()`, which is true in every group),
`groups.add / remove / moveTab`. `activeTabProperty()` follows the active group = the last one with focus inside
(`focusWithin`) or a mouse press. A move between groups is applied with `updating` suppressed, so `allTabs()`
sees only a permutation and the host's listener never marks the tab `closed`. An emptied group closes
(`collapseIfEmpty`) unless `setKeepEmptyGroups(true)` (the workbench). Tabs open in the active group.
Cross-group drag: mouse filters on each tab pane (`installTabDrag`: press on a header → `EditorGroups.tabAt` via the
skin's `getProperties().get(Tab.class)`, release over another group → `moveTab` in `runLater`); within a group the
skin's `REORDER` stays. Test seam `tabsForTest()` = the active group's modifiable list.

Entry points: tab menu submenu "Editor Groups" (`EditorTabMenu.groupsMenu`: split right/down, move next/previous,
join), View → Editor Layout (`ShellMenuBar`: layouts, Split Right, Focus Next Group, Move Tab to Next Group,
Output Beside the Editor), shortcuts in `UnifiedShellView.handleEditorGroupShortcut`: Ctrl+\ (Shift = down),
Ctrl+Alt+←/→ focus group, Ctrl+Alt+Shift+←/→ move tab (Ctrl+1…9 belong to bookmarks; Ctrl+Alt+digit is AltGr).

Bottom-dock panels into the editor area: `EditorBottomDock.moveToEditorArea(key)` / `moveToDock(key)` /
`isInEditorArea(key)` through the `EditorArea` the host sets (`groups.hostPanel` / `releasePanel`); a
re-`register` keeps the place; `show/select/markUpdated` skip such a panel, `isShowing(key)` is true.
`EditorHost.setOutputInEditorArea` for OUTPUT; the debug pane is not offered yet.

**XSLT Workbench** (`XsltWorkbench`, `EditorHost.xsltWorkbench()`): `open(xml, xslt)` → layout `TWO_COLUMNS`
(keep empty groups), XML → group 0, XSLT → group 1, OUTPUT → panel zone (extras: names, Live toggle bound
bidirectionally to `TransformPanel.livePreviewProperty`, Close), `TransformPanel.useStylesheetDocument` /
`useInputDocument` / live preview on, first run. Text changes of both documents → `requestLivePreview` (the panel's
own trigger only follows the active caret). Closing one of the two documents, the OUTPUT ✕ (`hide`) or Close →
`close()`: previous layout, OUTPUT back in the dock, live preview as before. The Transform panel comes from
`setTransformPanelProvider` (shell: cached side panel). Remembered in `xslt.workbench.open/input/stylesheet`,
reopened by `UnifiedShellView.restoreXsltWorkbench` after start (not in AOT training). Entry points: Transform
panel tool row `#transform-workbench` (Options & Tools), Tools → XSLT Workbench, tab menu "Open in XSLT Workbench" (XSLT or XML tab);
`openWith(doc)` asks for the missing document (`DialogHelper.choose`, "Open a file…").
The block view (`.claude/rules/xslt-blocks.md`) takes its example input from the workbench: `panel()` = the Transform panel in
use, `chooseInput()` = pick another input.
Tests: `EditorGroupsTest`, `XsltWorkbenchTest`.
