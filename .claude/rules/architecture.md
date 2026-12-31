# Architecture Quick-Reference

## The Unified Shell (the entire UI)

```
FxtGui → /pages/tab_unified_shell.fxml → UnifiedShellController → UnifiedShellView
┌──────────────────────────────────────────────────────────────────────┐
│ menu bar (File · Edit · View · Tools · Help; macOS: system menu bar) │
├──┬──────────────┬──────────────────────────────────────┬─────────────┤
│A │ Side panel   │ header (breadcrumb · search · theme) │ Inspector   │
│c │ (per         ├──────────────────────────────────────┤ (Properties │
│t │  activity)   │ file tabs · editor toolbar           │  panel)     │
│i │              ├──────────────────────────────────────┤             │
│v │              │ EditorHost (Text/Tree/Graphic views) │             │
│B │              │                                      │             │
│a ├──────────────┴──────────────────────────────────────┴─────────────┤
│r │ status bar (Ln/Col · type · XSD indicator · memory · file)        │
└──┴───────────────────────────────────────────────────────────────────┘
```

The shell logic lives in `controls/shell/`. The **chrome** (root BorderPane, header bar,
editor toolbar, status bar, work-area skeleton) is defined in `pages/shell.fxml` and loaded
by `UnifiedShellView` via the `fx:root` pattern (so it is Scene-Builder-editable); the dynamic,
`EditorHost`-dependent custom controls are built in `UnifiedShellView.initialize()` and injected
into the FXML `fx:id` placeholders (activityBarHost, sidePanelHost, viewSwitchHost, the wrappers).
Legacy per-tool tabs/controllers are gone; `controller/` only keeps `UnifiedShellController`.

## Key Shell Classes

| Class | Purpose | Location |
|-------|---------|----------|
| `UnifiedShellView` | Shell layout, editor toolbar, status bar, activity→panel wiring | `controls/shell/` |
| `ShellMenuBar` + `ShellMenuItem` | Menu bar (layout `views/ShellMenuBar.fxml`); items call the shell's existing actions via `UnifiedShellView.runFromMenu`, enabled state follows the active document. Accelerators only *display* the shortcuts — `UnifiedShellView.handleShortcut` consumes the key first and stays the executing path | `controls/shell/` |
| `MacMenuIntegration` | macOS only (NSMenuFX, the sole class referencing it): system menu bar, application menu (About/Updates/Settings/Hide/Quit), Window menu. The app-menu *title* comes from the bundle's `CFBundleName`, not from code. **Gotcha:** NSMenuFX builds native key equivalents from Shift/Alt/Meta/Control only and ignores `Shortcut` — every item it receives gets its accelerator respelled with `Meta` (`nativeAccelerator`). Quit/Exit/Cmd+Q all go through `UnifiedShellView.requestExit()` (a `WINDOW_CLOSE_REQUEST`); window-level chords (Shortcut+Q, Ctrl+Tab, Ctrl+F4) run as an event *filter* on the shell | `app/` |
| `Activity` / `ActivityBar` / `ActivitySelectionModel` | Activity Bar (Explorer…Settings + plugin activities before Settings), stable ids; `Activity` is a class (constants + `values()` incl. `PluginManager` activities), compare with `==` | `controls/shell/` |
| `ShellBootstrap` | Startup/shutdown tasks, scheduler | `controls/shell/` |
| `EditorHost` | Center: file tabs (`EditorTab`) in up to three editor groups (`EditorGroups`, split editor — never touch a group's `TabPane`, use `allTabs`/`selectedTab`/`selectTab`; see `.claude/rules/editor-groups.md`), view-mode switching, schema/schematron binding, tool tabs, welcome page. Keeps the public API; the work is split into package-private collaborators holding the host: `EditorDebugSupport` (debug sessions, breakpoint gutters, inline values, launch configs), `EditorSchemaBinding` (schema binding + auto-detection, `XmlSchemaProvider` of XML tabs), `EditorSchemaLookup` (Inspector `resolveActiveXml*`, bound declaration, Go to Definition / reveal), `EditorFileSync` (read on open, save / Save As / exit prompts, external changes) | `controls/shell/editor/` |
| `EditorTabMenu` | Right-click menu of every editor tab (installed by the `EditorHost` tabs listener): Reload from Disk, Close, Close Others, Save, Save As…, Copy Path, Reveal in File Manager (`DesktopActions.reveal`), Reveal in Explorer Panel (`setRevealInExplorerHandler` → `ExplorerPanel.revealFile`); actions target the clicked tab, tool/diff/PDF tabs only get Close/Close Others. Tabs reorder by drag (`TabDragPolicy.REORDER`, a permutation; `openDocuments` follows the tab order) | `controls/shell/editor/` |
| `ExternalChangeMonitor` + `DiskStamp` / `ExternalChangePrompt` | Polls open tabs' files off-thread (2 s while the window is focused + on focus gain; no `WatchService` — network drives); `EditorFileSync.handleExternalChanges` asks Reload/Ignore or Keep/Close. Every editor write must go through `EditorFileSync.write()` so the stamp follows. XSD tabs also watch the files their current model pulls in (`XsdSchema.getDependencyFiles`, stamped by `XsdUiParser.Result.dependencyStamps` where the parse ran, kept in `EditorTab.dependencyStamps`; a model behind the text is not watched): one `ExternalChangePrompt.dependencyChanged` per tab, Reload = `EditorTab.reparseFromDependencies` (same text, new model). A stamp change with an unchanged `DiskStamp.checksum` asks nothing. XML tabs watch their bound schema through `EditorTab.boundSchemaWatch` (stamped in `loadXmlSchemaProviderAsync`, also when it fails) and refresh without asking (`refreshBoundSchema`: the view first, because the provider shares its data). A new `XsdGraphView` takes over open cards, zoom and scroll via `adoptViewState` (cards keyed by label path, ids do not survive a parse) | `controls/shell/editor/` |
| `EditorBottomDock` | `EditorHost.setBottom`: hosts the transform `TransformOutputPanel` ("output") and, during a session, the `XsltDebugPane` ("debug") behind an OUTPUT \| DEBUG strip (shown only for ≥ 2 panels); height persisted (`editor.bottomDock.height`) | `controls/shell/editor/` |
| XSLT debugger (`XsltDebugController`, `XsltDebugPane`, `DebugSession`, …) | Breakpoints, stepping, variables, watches, coverage, XQuery/Schematron debugging - details in `.claude/rules/xslt-debugger.md` (loads with the debugger files) | `controls/shell/editor/debug/`, `debugger/` |
| Schema data of XML tabs (`SharedSchemaData` → `XsdDocumentationService.processXsdOnDemand`) | The element map holds only what was asked for: `XsdExtendedElement.getChildren()` adds an element's content on first read (`contentLoader`, one at a time under the service lock). Never iterate `getExtendedXsdElementMap()` in editor code — find elements with `XsdElementPaths.find` / `findClosest` or `XsdDocumentationData.declarationsNamed`. The full tree (`processXsd`) has a path per order of components that contain each other (UBL: 261 declarations, > 8 million paths) and stays for the documentation only, guarded by `MemoryGuard` and limited by `ElementScope`: `AUTOMATIC` documents every path up to `maxElementPaths()`, else each declaration once (`processForDocumentation`; iterate `XsdDocumentationData.getDocumentedElements()`, never the map, and use `getDocumentedElement()` for the content of a repeated place) | `service/`, `domain/`, `controls/v2/editor/services/` |
| `ViewMode` | `TEXT` / `TREE` / `GRAPHIC` / `OVERVIEW` / `PREVIEW` (no Grid mode — Graphic shows the XSD diagram for schemas, the instance grid for XML-family files, blocks or grid for XSLT (`.claude/rules/xslt-blocks.md`); OVERVIEW is XSD-only, PREVIEW HTML-only, both hidden in the switch otherwise). A switch keeps the place: `EditorTab.setViewMode` takes a `ViewAnchor` (Text: caret line/offset; structured: the selected node as a child-index path — XML child elements, XSD structural children (`xsdModelIndexPath` ↔ `navigateXsd`), JSON members/items (`JsonTextLocator`)) and `restoreAnchor` reveals it in the new view (`revealLine`, `revealXsdNode`, tree `selectNode`, grid `revealProblem`) or, in Text, finds the range (`XmlElementAtCaret.rangeOf` / `JsonTextLocator.spanAt`), moves the caret and tints it (`EditorView.setLinkedNodeLines` → paragraph style `linked-node-line`, cleared on edit or when the caret leaves) | `controls/shell/editor/` |
| `SchemaOverviewView` (+ `ComponentDetailsPane`, `AttributesPane`, `IdentityConstraintsPane`, `AssertionsPane`, `NamespacesPane`, `SchemaReferenceDialog`, all FXML) | XSD **Overview** view mode, a schema overview: table of all top-level schema children (`OverviewRows` texts/icons), Insert/Append per `GlobalComponentKind`, Import/Include dialog, move (Ctrl+↑/↓, drag) and Sort via `ReorderSchemaChildrenCommand`, rename with references (`RenameGlobalComponentCommand`, test hook `setReferenceUpdateResponder`), annotation cell; lower tabs per selection. Talks to `EditorTab` only through `SchemaOverviewHost` (`execute` = `executeAndApply`, `selectionChanged` drives the Inspector); `EditorTab.ensureOverview`, refreshed by `renderStructured`; `run(title, check, cmd)` shows blocked checks via `EditRuleDialogs` | `controls/shell/schema/overview/` |
| `EditorView` + `XmlEditorView`/`JsonEditorView` (`EditorViews` factory) | Per-file-type text editor adapter (wraps `XmlCodeEditorV2`) | `controls/shell/editor/` |
| `ExplorerPanel`, `ValidationPanel`, `TransformPanel`, `FavoritesActivityPanel`, `FopPanel`, `FundsXmlPanel` | Side-panel content per activity | `controls/shell/editor/` |
| `FavoritesMenu` | Star menus over `FavoritesService` (not observable → menus rebuild `onShowing`): per type (`create`/`submenu`, panel file pickers) and the type-independent **quick access** (`allItems`, `quickAccessItems`, `installQuickAccess` + `QuickAccess` record from `UnifiedShellView.favoritesQuickAccess`) behind the header star `#header-favorites`, the Explorer star `#explorer-favorites` and File → Open Favorite; the Explorer's FAVORITES \| RECENT tabs (`explorer.favRecent.tab`) list the store directly (`refreshFavorites`, also on Ctrl+D and when the panel is shown again) | `controls/shell/editor/` |
| `SettingsPanel`, `SchemaLibraryView`, `SignatureView` + `PageNavigator` | Activities whose content is a main-area page (tool tab). Their side panel is a `PageNavigator`: the page's sections (Settings groups with search, library tabs, signature actions), current one marked. Tool tabs hide the Inspector (`UnifiedShellView` chrome updater) without changing the user's choice | `controls/shell/editor/` |
| `SchemaLibraryService` / `SchemaCatalogParser` | Namespace→schema mappings, catalogs, bundled list; consulted first by all resolvers | `service/`, `service/catalog/` |
| `LocalSchemaCopies` | Downloaded imports/includes are copied next to the referencing schema under their original name (relative layout kept; `http(s)` → last segment) and read from there; never overwrites, never writes into the app cache, falls back to the md5 cache file when the folder is not writable; `-Dfxt.schema.localCopies=false` (set by the test task) turns it off. Resolver order everywhere: local file / local copy → Schema Library → URL / namespace download, each download then `localize`d — `XsdNodeFactory` (imports + includes), `SchemaResolver` (`ValidationResourceResolver` local-first, `copySources` maps copies to their URL for nested references; `resolveImport`/`resolveInclude`), `XsdDocumentationService.resolveSchemaReference`, `XsdSampleXmlValidator` | `service/` |
| `EditorWelcomePane` | Welcome/Dashboard (quick actions, task list, stats/trend only once they show data; first start offers "Open an Example" = `ExampleFiles`, bundled in `resources/examples/getting-started/`) | `controls/shell/editor/` |
| `FundsXmlHint` + `FundsXmlHintBar` | One-time bar above the editor offering the FundsXML extension when a FundsXML document is opened while it is off (`EditorHost.setDocumentLoadedHandler`) | `controls/shell/editor/` |
| `GridViewShell` → `XmlGridView` / `JsonGridView` | Grid shown in Graphic mode for XML / JSON (shared header + placeholder) | `controls/shell/editor/` |
| `GridSelectionStatistics` + `ValueStatistics` / `StatisticsFormat` / `GridStatisticsReport` | Key figures of the selected grid cells (`GridCanvasView.selectedCellValues`, `addCellSelectionListener`): kind by majority (number `BigDecimal`, date incl. zones, text), from `BACKGROUND_CELLS` on off-thread. `GridViewShell.selectionStatisticsProperty` → `EditorHost.activeGridStatisticsProperty` (active tab, Graphic only; tab hook `onGridCreated`) → status-bar button `#status-grid-stats` in `UnifiedShellView` → `controls/shell/GridStatisticsPopup` (FXML; copy figures/values as TSV+HTML, export XLSX/CSV through `ReportWriters`, `ExcelReportWriter` writes plain numbers as number cells). Tests reach the package-private canvas hooks through `GridSelectionTestAccess` | `controls/v2/xmleditor/view/stats/`, `controls/shell/` |
| `CsvGridView` | Graphic mode of CSV documents (`OpenDocument.isCsv()`: `.csv`/`.tsv` file or untitled document named so, e.g. a FinDatEx workbook opened as CSV): `TableView` over `CsvIndex` (header row = sticky column header, `detectHeaderRow` passes over title rows, user choice via row menu; `#` = text line), no data of its own — `EditorTab.refreshCsvGrid` re-indexes per `textRevision` (off the FX thread ≥ 2 MB), edits go back as one `replaceText` (`rowEdit` keeps unchanged fields' raw text, `merge` = one undo step; paste TSV, Delete, type-to-edit). Marks: `setProblems` (from `EditorHost.setActiveProblems`) → `placeOf(line, column)` → cell class `fxt-csv-mark-error/warning/info` + tooltip, column 0 → row number. Grid focus moves the caret (Inspector CSV section follows); `revealProblem` selects the cell. Opens in the grid by default (`EditorHost.openCsvInGrid`, setting `csv.openAsGrid`) | `controls/shell/editor/` |
| `GridCanvasView<N>` + `GridModelAdapter<N>` | Model-agnostic grid canvas (render, scroll, hit-test, inline edit, search); collaborators in the same package hold a reference to the view: `GridPainter` (palette + all drawing), `GridTableInteraction` (table clicks, cell-range selection, hover, sort — from `backgroundSortRows` (20,000) rows on a worker: `GridModelAdapter.prepareSort` (FX snapshot → worker `SortElementsCommand.sortedRows` → FX apply, `STALE` when `CommandManager.getRevision` moved, computed again once; XML applies `SortElementsCommand.ofOrder` and `RepeatingElementsTable.reorderRows`, no rebuild unless `rebuildCount` changed), wait cursor via `GridCanvasView.setBusy`, the context menu sorts through `ViewActions.sortTable`; TSV clipboard; Excel-like multi-range selection: `extraRanges` beside the active range (Ctrl+click toggles a cell, Ctrl+click on a header adds the column, Ctrl+Shift extends the active range), several ranges copy as one column and delete through `GridModelAdapter.deleteCellRanges` as one composite command), `GridInlineEditor` (inline edit field / type-aware widget), `GridDragSupport` (node drag & drop, column-header moves, column / name-column separator drags); `XmlCanvasView`/`XmlGridAdapter` bind XML, `JsonCanvasView`/`JsonGridAdapter` bind JSON. Block layout: each container's children are a nested block docked at its value column (own name-column width, `FlatRow.groupSiblings` for sibling groups); repeating groups are a `RepeatingElementsTable` beside the name cell, drawn and hit-tested only through its drawn-grid API (`drawnRowCount/drawnColumnCount/drawnColumnX/drawnRowTop/cellAt` → `DrawnCell` CORNER/header/row-number/data, with the filter row also FILTER_CORNER/FILTER; never assume data starts at drawn row 1 — `headerRows()` / `cellRect` / `filterCellRect`) so the flipped orientation (`setFlipped`) shares one renderer; the per-column **filter row** (Ctrl+Shift+L, menu Filter Row; syntax in pure `ColumnFilter`: contains, wildcards, `= <> > >= < <=`, `a..b`, `|`, `/regex/`, `!`) filters inside the table — `getRows()` = shown rows (all indices, edits, selection, copy use them), `getAllRows()` = every row (sort, widths, type detection), state per group key in `GridViewState.columnFilters` / `isFilterRowShown` (view only, applied in `configureTable`); an opened table cell is a `GridBlock` (its rows from `GridRecord.flattenCell(col, viewState::isTable)` = `FlatRow.flattenCellContent`, laid out by the shared `GridBlockLayout` in cell-local coordinates, drawn by `GridPainter.renderBlock` with the root's `drawRowAt`, clicks via `handleBlockClick`; hover, cursor, context menu, separators, column handles/header drags and drag & drop go through `pointerAt` (record `Pointer`: deepest row/table + its coordinate system); a cell's top block stores its name-column width under `cellBlockKey` (group[n]/#cell/column); tables inside get `configureTable` + `createCellGrid` → recursion to any depth; layout invalidation runs upward through `RepeatingElementsTable.setParentInvalidator`; `blockOrigin`/`rowOrigin` place editors; `forEachLiveRow` visits every row incl. opened cells); a column with several same-name children is one complex cell (`XmlGridRecord.cellMembers`); expand state (any depth), selection, dragged widths, table/flip choices and open table cells (`cellExpansion`, "row:column") live in `GridViewState`, keyed by `GridModelAdapter.stableKey` (XML positional XPath, JSON path) so they survive the row rebuild after every edit; optional adapter hooks: `typeTargets`/`changeType` and `canDrag`/`dropRow`/`dropText` exist for XML and JSON (JSON moves across containers with `ReparentNodeCommand`), `sourceLine` (validation markers), `pasteCells`, filters and formulas are XML-only — multi-node table edits (insert/append row, insert/rename column, TSV paste) are built by `TableEditOps` as one `CompositeXmlCommand`, for JSON by `JsonTableEditOps` as one `CompositeJsonCommand` (both roll back on a failed part). XML entry helpers: `GridViewShell.sidePanel()` (header toggle, pref `grid.entryHelpers`) → `GridEntryHelpersPanel` (FXML) over `EntryHelperModel` (Siblings/Children/Values from `XmlSchemaProvider.getValidChildElements`/`getValidAttributes`/`isChildElementRequired`), following `GridCanvasView.addSelectionListener` | `controls/v2/xmleditor/view/`, `controls/jsoneditor/grid/` |
| `JsonEditorContext` + `controls/jsoneditor/commands/` | Shared JSON model + undo stack across Text/Tree/Graphic (JSON counterpart of `XmlEditorContext`) | `controls/jsoneditor/editor/` |
| `InspectorPanel` + `InspectorKeyValueList` | Right-hand Properties panel after Figma node 33:2 (top bar with favourite star / ⋮ menu, node header, full-width section bars, in-place editors that read as values; facet/attribute rows in `InspectorKeyValueList`). Schema facts come from `SchemaDerivation` (base type, derivation, compositor order) and the `EditorHost.resolveActiveXmlElement*` / `resolveActiveXmlAttributeInfo` / `resolveSchemaUsages` resolvers. For an XML element, `XsdInstanceLocator` maps the instance path to its declaration in the bound XSD's V2 model (`EditorHost.resolveActiveXmlSchemaDeclaration`); edits go through `editActiveXmlSchemaDeclaration` → `SchemaEditTarget` as commands on the XSD's own tab (opened behind the XML tab if needed; included/imported declarations stay read-only), and saving the XSD reloads the schema facts of XML tabs bound to it. Sections hidden after the first `refresh()` keep their content out of the scene graph until first shown (`deferHiddenSectionContent`, telemetry AZ: 1,489 → 256 nodes at start) — tests reach such controls through `sectionNodeForTest(id)`, not `lookup` | `controls/shell/inspector/`, `controls/shell/schema/` |
| `XsdTreeView`, `TypeLibrary`, `NodeContextMenu`, … | Schema activity views | `controls/shell/schema/` |
| `*Runner` (ValidationRunner, TransformRunner, FopRunner, …) | Off-thread workhorses for panel actions | `controls/shell/editor/` |
| `SchemaAnalysisRunner` → `SchemaAnalysisData`; `SchemaAnalysisView` + `*Section` (Statistics, Types, Quality, Identity Constraints, XPath) | Schema Analysis tool tab; `SchemaAnalysisReport` builds the `report/ReportModel` that the CSV/JSON/HTML/PDF/XLSX writers render | `controls/shell/editor/analysis/`, `controls/v2/editor/statistics/{,report/}` |
| `ConstraintRow` + `XsdDiagramOptions` | Constraint lines on diagram cards: `XsdVisualTreeBuilder.constraintsOf` collects them (element or attribute card: identity constraints of the declaration, `ref=` resolved; `xs:assert` / `xs:assertion` along the type's base chain) as a supplier on `VisualNode`, re-asked in `updateFromModel` because `assertions` is no structural change; `XsdNodeRenderer` draws at most 4 + "+N more"; `XsdDiagramOptions.showConstraintsProperty` (pref `xsd.diagram.showConstraints`, View menu) reaches every open `XsdGraphView` through a weak listener and only changes the layout Field targets (option `XsdDiagramOptions.showConstraintTargetsProperty`, pref `xsd.diagram.showConstraintTargets`, default off; Inspector DISPLAY section `inspector-display-settings` shown for XSD documents + View menu): `XsdVisualTreeBuilder.addIncomingConstraints` walks the card's *visual* ancestors (so shared types match per place) and matches selector + field with `editor/usage/IdentityConstraintTargets` → `ConstraintRow.incoming()` rows (outlined label, muted text); `XsdGraphView` re-asks every card's source on toggle (`VisualNode.refreshConstraints`). Docs: `IdentityConstraintTargetIndex` (via `IdentityConstraintPaths`) → `DiagramConstraint.incoming` rows (role `OWNER` links the declaring element) and the detail page's `incomingConstraints` section; option `XsdDocumentationService.setShowConstraintTargets` / `DocOptions.showConstraintTargets` | `controls/v2/view/` |
| `TypeFrame` | Type frames of the Graphic view: `XsdVisualTreeBuilder.resolveTypeReference` records the children a named complex type added to a card as a `TypeFrame` (child-index range, nested for an `xs:extension` base, innermost first; skipped for a type editor's root type via `withEditableRootType`, set by `XsdGraphView.setRootKind`); `layoutNode` reserves title/padding and sets the bounds, `renderTypeFrames` draws them behind the cards (tokens `-fxt-type-frame-*`). Nodes inside are read-only: `VisualNode.lockingFrame()` (innermost frame up the parents) / `contentLockingFrame()` (also an element whose whole content is a frame) gate the graph's keys, drag & drop (`blockInsideTypeFrames`), the context menu (`Edit Type '…'`, changing items disabled) and `EditorHost.editActive*` (`refuseLockedSelection`, `editActiveAddingContent`); the Inspector shows `typeLockBox`. Double-click on a frame title opens the type editor | `controls/v2/view/` |
| `SchemaReferenceGraph` | One reference graph per schema (globals, every `type`/`base`/`ref`/`substitutionGroup` edge, unreferenced vs. unreachable, Tarjan cycles) shared by statistics, quality checks, `TypeUsageFinder` and the flatten transformer | `controls/v2/editor/usage/` |

## XSD Editor V2 (model layer under the shell)

### Data Flow
```
XSD File → XsdNodeFactory → XsdNode Tree → shell views (Tree/Graphic)
                              ↓
                     PropertyChangeEvents
                              ↓
                    Commands (execute/undo)
```

| Class | Purpose | Location |
|-------|---------|----------|
| `XsdEditorContext` | Central coordinator | `controls/v2/editor/` |
| `CommandManager` | Undo/Redo stack (100 history) | `controls/v2/editor/commands/` |
| `SelectionModel` | Tracks selected nodes | `controls/v2/editor/selection/` |
| `XsdSerializer` | Model → XSD XML | `controls/v2/editor/serialization/` |
| `XsdNodeFactory` | XSD XML → Model | `controls/v2/model/` |

The XML-instance counterpart lives in `controls/v2/xmleditor/` (`XmlEditorContext`,
own `commands/`, `StreamingXmlParser`, canvas views). `EditorHost` keeps ONE shared
context per document across Text/Tree/Graphic so undo history survives mode switches.

### Command Pattern (CRITICAL)
```java
// WRONG - direct modification
element.setName("NewName");

// CORRECT - via command
commandManager.executeCommand(new RenameNodeCommand(element, "NewName"));
```

**Schema top level (Overview):** `GlobalComponentKind` (kinds + symbol spaces + `create`), `SchemaLayoutRules` (directives before `defaultOpenContent` before components; names per symbol space), `AddGlobalComponentCommand`, `ReorderSchemaChildrenCommand` (`sorted` / `moved` / `movedTo`, `XsdNode.reorderChildren` = one `children` event), `RenameGlobalComponentCommand` (+ references via `SchemaReferenceGraph`, own namespace only), `EditSchemaReferenceCommand`, `ChangeNamespaceDeclarationCommand` (`XsdSchema.replaceNamespaces`, blocks used prefixes / the XSD prefix), `EditIdentityConstraintCommand`, `AssertCommands.Add/Edit` (complexType `xs:assert`), `AddAttributeGroupRefCommand`, `ChangeNotationCommand`, `XsdCompositeCommand` (several parts, one undo step, rollback). Serialization keeps document order by default (`XsdSortOrder.PRESERVE`); schema-level `xs:annotation` is an `XsdAnnotation` child (the `XsdSchema` documentation API delegates to the first one), plus `XsdNotation` and `XsdDefaultOpenContent`.

**34 Concrete Commands:**
- Structure (14): `AddGlobalTypeCommand` (top-level complex/simple type; dialog `controls/shell/schema/NewTypeDialog`, name rule `XsdEditRules.addGlobalType`), `AddElementCommand`, `AddContainerElementCommand`, `AddAttributeCommand` (both `.of(parent, NewElementSpec / NewAttributeSpec)` = new node with all properties in one step, checked by `XsdEditRules.newElementProperties` / `newAttributeProperties`; dialog `controls/shell/schema/NewNodeDialog`), `AddSequenceCommand`, `AddChoiceCommand`, `AddAllCommand`, `AddCompositorCommand`, `DeleteNodeCommand`, `DeleteNodesCommand` (several nodes, one undo step), `MoveNodeCommand` (graphic-view drag-and-drop: `controls/v2/view/XsdDropPlanner` computes parent/index before/after/into, rule check and shared-type confirmation), `CopyNodeCommand` (Ctrl-drag: deep copy at an exact index), `DuplicateNodeCommand`, `PasteNodeCommand`
- Properties (9): `RenameNodeCommand`, `ChangeCardinalityCommand`, `ChangeTypeCommand`, `ChangeFormCommand`, `ChangeUseCommand`, `ChangeSubstitutionGroupCommand`, `ChangeDocumentationCommand`, `ChangeDocumentationsCommand`, `ChangeAppinfoCommand`
- Facets (3): `AddFacetCommand`, `DeleteFacetCommand`, `EditFacetCommand`
- Constraints (5): `AddPatternCommand`, `DeletePatternCommand`, `AddEnumerationCommand`, `DeleteEnumerationCommand`, `ChangeConstraintsCommand`
- Assertions (2): `AddAssertionCommand`, `DeleteAssertionCommand`
- Persistence (1): `SaveCommand`

---

## Threading Model

| Context | Pattern |
|---------|---------|
| UI Updates | `Platform.runLater(() -> { ... })` |
| Background Work | `FxtGui.executorService.submit(() -> { ... })` |
| Periodic Tasks | `ShellBootstrap` scheduler |
| Thread Pool | `ThreadPoolManager` (centralized) |

---

## Auto-Update Subsystem

See `.claude/rules/auto-update.md` (loads when working on `*Update*` services or `update-helper/`).

---

## Observable Model Pattern
```java
// All XsdNode subclasses use PropertyChangeSupport
private final PropertyChangeSupport pcs = new PropertyChangeSupport(this);

public void setName(String name) {
    String oldName = this.name;
    this.name = name;
    pcs.firePropertyChange("name", oldName, name);  // Triggers UI update
}
```

---

## FXML

| File | Purpose |
|------|---------|
| `tab_unified_shell.fxml` | Bootstrap page; its `UnifiedShellController` instantiates `UnifiedShellView` |
| `shell.fxml` | The shell chrome (`fx:root` BorderPane: header · toolbar · status bar · work-area skeleton + `fx:id` placeholders), loaded by `UnifiedShellView`; **the Scene-Builder-editable layout** |
| `panels/<Class>.fxml` | Activity side panels and their panes (Explorer, Validation, Transform, FOP, FundsXML, Search, Favorites, Type Library, Problems, Transform Output) |
| `views/<Class>.fxml` | Main-area pages and embedded views (Settings, Schema Library, Signature, Welcome, Documentation, Favorites Manager, Query Console, Execution Stats, Schema Analysis + sections, grid header, XSD properties / documentation / appinfo editors, Schematron builder and template library) |
| `dialogs/<Class>.fxml` | Content of the `DialogPane`; buttons, result converter and theme stylesheets stay in code |
| `inspector/<Class>.fxml` | `InspectorPanel` and `AppInfoFieldsEditor` |

Every file is named after the class that loads it (`FxmlViews.load(this, "/pages/…")`, `fx:root`,
the class is root and controller). Panel FXMLs declare no `stylesheets=` — they inherit the shell
root's sheets so the `ThemeManager` Light/Dark switch keeps working. Canvas/editor views, cells and
data-generated content (`ActivityBar`, `FavoritesMenu`, `NodeContextMenu`, `FacetsPanel`, …) stay in code.

## CSS

- `css/design-tokens.css` — `-fxt-*` variables (Light + Dark), saturated blue `#1373D9` primary (Thunderbird-Supernova look); workflow families `-fxt-wf-<id>-{accent,fg,fill,bg,border,rail}` and action aliases `-fxt-action-*` (Java mirror: `controls/theme/Workflow`, `ActionColor`; guarded by `WorkflowTokensCssSyncTest`)
- Workflow colour scope: `ActivityBar` and `UnifiedShellView` put `fxt-wf-<id>` on the rail button / side-panel host (`WorkflowStyle.apply`); `unified-shell.css` scopes title, primary action, row hover and badge rules by that class
- `css/unified-shell.css` — all shell styling (`fxt-*` classes)
- `css/fxt-theme.css` — **generated** from `scss/input.scss` + partials (`cd src/main/resources/scss && npm run build`); edit the `scss/_*.scss` partials, never the CSS directly. `scss/xml-highlighting.css` is not part of that build — `XmlCodeEditorV2` loads it as is
- Figma source of truth: file `oqJVcInD6RgKaQ4dYmMWYh` ("FreeXmlToolkit — UI Modernization")
