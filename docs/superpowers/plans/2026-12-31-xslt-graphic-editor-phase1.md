# Graphical XSLT Editor, Phase 1: Block View — Implementation Plan

> **For agentic workers:** work task by task and tick the steps (`- [ ]`). If the superpowers skills are installed, use
> `superpowers:subagent-driven-development` or `superpowers:executing-plans`.

**Goal:** Opening an XSLT document in the Graphic view shows its templates as editable blocks with example values from a
real input document, without ever changing text the user did not edit.

**Spec:** [`2026-12-31-xslt-graphic-editor-design.md`](../specs/2026-12-31-xslt-graphic-editor-design.md). Read it
completely before task 1. The mock-ups are in `docs/superpowers/specs/assets/2026-12-31-xslt-graphic-editor/`; open the
PNG named in a task before writing its UI.

**Architecture:** `service/xslt/blocks` (no JavaFX) scans the text into blocks with offsets, turns blocks into rows and
computes text edits. `controls/shell/editor/blocks` shows the rows in a virtualised `ListView`. `EditorTab` connects both
the way it connects `CsvGridView`: the text is the model, each edit is one `replaceTextRegion`.

**Branch:** `feature/xslt-block-view` from `main`. Commit after each task, prefix `feat(xslt-blocks):`, `test(…)`,
`docs(…)`. Do not push and do not open a pull request until the maintainer says so.

## Global constraints

- `CLAUDE.md`, `.claude/rules/*` and `STYLE_GUIDE.jsonc` apply. Read `.claude/rules/architecture.md`, `appearance.md` and
  `editor-groups.md` before task 4.
- No new dependency. No model of the stylesheet besides the text.
- Nothing heavy on the FX thread: scan texts above 256 KB, and always run example values, on a worker.
- Layout in FXML (`pages/views/…`), texts through `I18n` in both bundles, icons `bi-*`, colours only as `-fxt-*` tokens.
- Existing tests keep their assertions. The one test that relies on the grid for XSLT is named in task 4.
- Run single classes with the exact name: `./gradlew test --tests "org.fxt.freexmltoolkit.…ClassName"`.
- If a fact in the spec turns out to be wrong, stop, write it down in the spec and ask. Do not work around it silently.

## File map

| File | Responsibility |
|---|---|
| `service/xslt/blocks/XsltBlock.java`, `BlockKind.java`, `XsltBlockTree.java` | Immutable block tree with offsets |
| `service/xslt/blocks/XsltBlockParser.java` | Text → `XsltBlockTree` |
| `service/xslt/blocks/XsltBlockRows.java`, `BlockRow.java`, `InlinePart.java` | Row rules of the spec, summaries, outline |
| `service/xslt/blocks/XsltBlockEdits.java` | Block operations → `EditPlan` |
| `service/xslt/blocks/XsltBlockRules.java` | What may stand where, with a reason |
| `service/xslt/blocks/values/ProbeInstrumenter.java`, `ExampleValueRunner.java`, `ExampleValues.java` | Example values |
| `controls/shell/editor/blocks/XsltBlockView.java` + `pages/views/XsltBlockView.fxml` | The view: header, palette, side column, list |
| `controls/shell/editor/blocks/XsltBlockCell.java` | One row |
| `controls/shell/editor/blocks/XsltInputTree.java` | Input tree with example values, drag source |
| `controls/shell/editor/blocks/InputDropMenu.java` | Drop menu |
| `controls/shell/editor/EditorTab.java`, `EditorHost.java` (modify) | Sub-switch, refresh, selection, undo, search, problems |
| `service/XsltTransformationEngine.java` (modify) | Overload of `transformSandboxed` with a message tap |
| `controls/shell/inspector/InspectorPanel.java` + FXML (modify) | Section EXAMPLE VALUES |
| `css/unified-shell.css` (modify) | `fxt-block-*` classes |

All paths are below `src/main/java/org/fxt/freexmltoolkit/` or `src/main/resources/`.

---

### Task 1: Prove example values on Saxon-HE 12.10

The riskiest assumption comes first. The spec's check used another engine version.

**Files:** test `src/test/java/org/fxt/freexmltoolkit/service/xslt/blocks/values/ProbeFeasibilityTest.java` only.

- [x] Write a parameterised test over every well-formed file in `release/examples/xslt` and `release/examples/xsl`: insert
      probes **into the text** in front of `value-of`, `sequence`, `copy-of`, `for-each`, `apply-templates`, `if`, `choose`
      and after `variable[@select]`, run original and copy with `transformSandboxed`, input `FundsXML_422_Bond_Fund.xml`.
- [x] Assert equal output after normalising timestamps and `generate-id()` values.
- [x] Give each run a limit of 10 s. `xpath_list.xslt` is expected to reach it with probes: assert a clean timeout instead.
- [x] Assert for a small stylesheet that the messages of a loop arrive pass by pass, with `position()` and `last()`.
- [x] Record per file: probes, messages, extra time. Put the summary into the spec, section "Checked before this design".

**Stop if** more than the known file fails, or if the extra time for `Check_FundsXML_File.xslt` is above 2 s. Report the
result and ask. Tasks 2–5 and 7 do not depend on example values and can go on.

### Task 2: Block parser

**Files:** create `XsltBlock`, `BlockKind`, `XsltBlockTree`, `XsltBlockParser`; test `XsltBlockParserTest`,
`XsltBlockParserExamplesTest`.

**Interfaces:**

```java
public record Range(int start, int end) { }
public record Attr(String name, String value, Range nameRange, Range valueRange, char quote) { }
public record XsltBlock(BlockKind kind, String name, Range range, Range startTag, Range content, int line,
                        List<Attr> attributes, List<XsltBlock> children) { }
public record XsltBlockTree(String text, String xsltPrefix, XsltBlock root, ParseError error) {
    public Optional<XsltBlock> blockAt(int offset);      // innermost block
    public List<XsltBlock> path(XsltBlock block);        // from the root
    public List<Integer> indexPath(XsltBlock block);     // element child indexes, as EditorTab.ViewAnchor uses
}
public static XsltBlockTree XsltBlockParser.parse(String text);   // never throws for bad markup
```

- [x] Look at `XmlElementAtCaret`, `XmlNodeSpanLocator` and `FormatPreservingMerge.Doc` first. Each has a private forward
      scanner. Extract a shared one if that stays small; otherwise write one here and say so in the commit. Saxon's and
      StAX's column numbers are not reliable enough for offsets.
- [x] Failing tests first: attribute with `>` in its value, single quotes, entities, CDATA, comments with markup,
      processing instructions, `xs:`/other prefixes, a stylesheet with prefix `x` for XSLT, `xsl:transform`, simplified
      stylesheet (literal root with `xsl:version`), CRLF line ends, BOM.
- [x] Every kind of the spec's table, including `CONTAINER` for `xsl:copy` with content and `CODE` for unknown elements.
- [x] Malformed text returns a tree with `error` (message and offset) and no root.
- [x] Examples test over all bundled stylesheets: for each block, `text.substring(range)` starts with `<` and ends with
      `>`; children lie inside their parent's content and do not overlap; attribute ranges give back the raw value;
      the error of the former `FundsXML_TechnicalReport.xsl` (repaired) is a case of `XsltBlockParserTest`.

### Task 3: Rows and edits

**Files:** create `XsltBlockRows`, `BlockRow`, `InlinePart`, `XsltBlockEdits`, `XsltBlockRules`; one test class each.

**Interfaces:**

```java
public static List<BlockRow> XsltBlockRows.of(XsltBlockTree tree, XsltBlock template, Predicate<XsltBlock> folded);
public static List<OutlineEntry> XsltBlockRows.outline(XsltBlockTree tree, XsltBlock template);

public final class XsltBlockEdits {   // every method returns the plan and the offset to select afterwards
    public record Edit(EditPlan plan, int selectOffset) { }
    static Edit setAttribute(XsltBlockTree t, XsltBlock b, String name, String value);  // null removes
    static Edit setText(XsltBlockTree t, XsltBlock b, String text);
    static Edit rename(XsltBlockTree t, XsltBlock b, String name);
    static Edit insert(XsltBlockTree t, XsltBlock target, Place place, NewBlock block); // BEFORE, AFTER, INTO
    static Edit delete(XsltBlockTree t, List<XsltBlock> blocks);
    static Edit move(XsltBlockTree t, List<XsltBlock> blocks, XsltBlock target, Place place);
    static Edit duplicate(XsltBlockTree t, XsltBlock b);
    static Edit wrap(XsltBlockTree t, List<XsltBlock> blocks, NewBlock wrapper);
    static Edit unwrap(XsltBlockTree t, XsltBlock b);
}
```

- [x] Row rules 1–6 of the spec, each with its own test. Use the `Fund` template of `Check_FundsXML_File.xslt` as a golden
      test for the rows of mock-up 06.
- [x] Edits are applied with `EditPlan.mergedRegion`, so each is one undo step.
- [x] A move keeps the moved source text, only its indentation changes.
- [x] A new block uses the stylesheet's prefix, indent unit, line end and quote character.
- [x] Rules: `param`, `sort`, attributes, `when`/`otherwise`, `with-param`, top-level declarations. Blocked edits return a
      reason text.
- [x] **Losslessness test** over all bundled stylesheets, with a fixed random seed: 200 random valid edits per file. After
      each edit the text outside the edited range is unchanged character by character, and the result parses. An insert
      followed by a delete gives back the original text.

### Task 4: Read-only block view in the shell

**Mock-ups:** `06-large-template.png` (list), `01-blocks-loop-selected.png` (header and chips).

**Files:** create `XsltBlockView` + FXML, `XsltBlockCell`; modify `EditorTab`, `EditorHost`, `unified-shell.css`, both i18n
bundles; test `EditorHostXsltBlocksTest`, modelled on `EditorHostCsvGridTest`.

Places in `EditorTab` / `EditorHost` that need a branch:

| Place | Change |
|---|---|
| `EditorTab.showViewMode` | XSLT + `GRAPHIC`: show the block view or the grid, by `xslt.graphic.subview` |
| `EditorTab.needsBackgroundParse` | Blocks do not need the XML model to be shown |
| `EditorTab.refreshStructuredFromText` | Blocks: scan again when `textRevision` changed, keep fold state, selection and scroll position |
| `EditorTab.captureAnchor` / `restoreAnchor` | Selected block ↔ `ViewAnchor`, both directions with Text, Tree and Grid |
| `EditorTab.resolveCaretXmlNode`, `applyCaretXmlNode` | Also run while the block view is shown, so `currentXmlSelection` follows the caret |
| `EditorHost.undoActive` / `redoActive` | Block view: always `view.undo()` / `view.redo()`, before the `xmlEditorContext` branch |
| `EditorHost.getActiveSearchTarget` | Return the block view's `XmlSearchTarget` |
| `EditorHost.setActiveProblems` | Pass the problems on, as for the CSV grid |
| `EditorHost.followGridStatistics` | Only when the grid is the shown sub-view |

- [x] Sub-switch Blocks | Grid in the header of both sub-views, last choice remembered.
- [x] `EditorHostXmlEditTest.xsltFamilyFileIsEditableViaInspectorPath`: select the Grid sub-view first, keep the assertions.
- [x] Virtualised `ListView` with a fixed cell size. No nested containers per level: the cell draws guide lines and tint.
- [x] Template selector, outline, scope line, folding, keyboard navigation, tooltips with the full expression.
- [x] States: empty stylesheet, malformed text (last good blocks greyed, error with a link to the line), larger than 2 MB.
- [x] Selecting a block moves the caret and the Inspector shows its existing XSLT sections. Selecting in Text and
      switching to Graphic selects the block.
- [x] Performance: a test in `perf/` measures scan + rows + first layout for `Check_FundsXML_File.xslt` against the
      spec's targets.

**UI checklist.** Kind: view in the Graphic position of an editor tab. Reference: `CsvGridView.fxml`. Read at `f729f3f`.

- [x] Root: `VBox` through `fx:root`, own class as `fxt-csv-grid`, background `-fxt-bg-canvas` — as the reference
- [x] Header: `HBox` with `fxt-grid-header`, title `fxt-grid-title` with a 15 px icon, subtitle `fxt-grid-subtitle` — shared
      piece, used by both `GridViewHeader.fxml` and `CsvGridView.fxml`
- [x] Header buttons: `toolbar-button` with a 14 px `IconifyIcon` and a tooltip — as the reference
- [x] Sub-switch: `ToggleButton` with `fxt-seg` in a `ToggleGroup` — shared piece, 4 FXML files and 2 classes use it. Not
      `fxt-view-seg`: that is the main view switch
- [x] Placeholder: `fxt-empty-state` with `fxt-empty-state-text` — the shared piece from `GridViewShell.placeholder`
- [x] Text sizes: `fxt-text-*` classes, never inline — `InlineFontSizeGuardTest`
- [x] Icon-only buttons have a tooltip or `accessibleText` — `AccessibilityAuditTest`
- [x] Every text exists in both bundles — `I18nBundlesTest`
- [x] Not copied from the reference: its table, its marked-cells buttons, its own search field (Ctrl+F is the shell's)

**UI check.** After the task is built, a second agent that did not write the view compares it with this checklist and the
two mock-ups, using screenshots in light and dark. It reports differences only. Fix them, then continue.

### Task 5: Editing in the view

**Files:** modify `XsltBlockView`, `XsltBlockCell`; test `XsltBlockViewEditTest`.

- [x] In-place editing of expressions, names and text. Completion through the existing `XPathCompletionProvider` and
      `XsltCompletionProvider`. Escape restores, Enter commits, an invalid XPath is marked but can be committed.
- [x] Palette: click inserts after the selection, drag inserts at the insertion line. New blocks open in edit mode.
- [x] Context menu with icon and text for every action: Edit, Insert before/after/into, Wrap in…, Unwrap, Duplicate,
      Move up/down, Copy, Cut, Paste, Show in Text, Delete. Clipboard content is plain XSLT source.
- [x] Shortcuts of the spec, added to `KeyboardShortcutsDialog` and `docs/reference/keyboard-shortcuts.md`.
- [x] Drag rows within the list. `XsltBlockRules` decides; a blocked target shows the reason as status text.
- [x] Tests: every action is one undo step, undo restores the exact text, selection follows the edited block, two quick
      edits in a row use fresh offsets, an edit in a split Text view of the same document refreshes the blocks.

**UI checklist and check:** as task 4, plus: menus use `SemanticIcon` with `ActionColor` roles
(`ActionColorMenuGuardTest`); dialogs only through `DialogHelper` (`DialogCreationGuardTest`).

### Task 6: Example values

Needs task 1 to have passed.

**Files:** create `ProbeInstrumenter`, `ExampleValueRunner`, `ExampleValues`; modify `XsltTransformationEngine`,
`TransformPanel` (package access to parameters is enough), `XsltBlockView`, `InspectorPanel`; test `ProbeInstrumenterTest`,
`ExampleValueRunnerTest`, `XsltBlockViewValuesTest`.

- [x] Overload of `transformSandboxed` with a `Consumer<net.sf.saxon.s9api.Message>` for probe messages. The existing
      method and its callers stay unchanged.
- [x] Probes as an `EditPlan` on the block offsets, on the same line. Limits, time limit and error behaviour as in the spec.
- [x] Values are never logged and never sent to telemetry: they are document content.
- [x] Input and parameters are the Transform panel's (`inputDocument()`, `collectParameters()`), so the XSLT Workbench, the
      live preview and the block view always use the same input.
- [x] Value column, pass stepper ("Position 1 of 5") for the innermost loop around the selection, "no match" and
      "{0} of {1} empty" warnings, hit count of loops, whether a condition holds.
- [x] Inspector section EXAMPLE VALUES with the values of all kept passes; a click selects that pass.
- [x] Tests: values inside nested loops belong to the right pass, tunnel parameters, `xsl:function` without context item,
      `current-group()`, the user's own `xsl:message` still reaches the OUTPUT panel, `terminate="yes"`, limits, a stylesheet
      with `xsl:result-document` writes nothing to disk, a second request replaces a running one.

**UI checklist and check:** as task 4, plus: the Inspector section is a `TitledPane` with `fxt-inspector-section` like the
others and is hidden when it has nothing to show.

### Task 7: Input tree and drop menu

**Mock-ups:** `02-drop-menu.png`, left column of `01-blocks-loop-selected.png`.

**Files:** create `XsltInputTree`, `InputDropMenu`; test `XsltInputTreeTest`, `InputDropMenuTest`.

- [x] Tree over the structure of the input: same-name siblings merged with their count, chains without content of their own
      shortened to `… / Positions / Position`, a first value per leaf, a dot on nodes the stylesheet uses.
- [x] Scanning the input runs on a worker. Inputs above the Large File limit show a hint instead of the tree.
- [x] Dragging a node computes the path relative to the context of the drop target (enclosing template match and loops).
- [x] Drop menu: loop with row, own template with `apply-templates`, group, count; the most likely choice first (repeated
      node: loop; leaf: value). A leaf dropped on an element inserts the value directly, without a menu.
- [x] Checkboxes for the columns to create, taken from the leaf children of the dropped node.
- [x] Tests: relative paths across loops, a node outside the current context, namespaces and `xpath-default-namespace`,
      attributes, generated code runs and gives the expected result for `FundsXML_422_Bond_Fund.xml`.

**UI checklist and check:** as task 4.

### Task 8: Documentation and completion

- [x] New page `docs/guides/transform-query/xslt-blocks.md`, linked in `mkdocs.yml` and from `xslt-workbench.md`; update the
      view-mode table in `docs/get-started/workspace-tour.md`, `docs/reference/inspector.md` and `settings.md`.
      (`settings.md` unchanged: both settings have no control on the Settings page; they are in `docs/administer/policies.md`.)
- [x] `ShellDocScreenshotGenerator`: block view in light and dark, on `Check_FundsXML_File.xslt`.
- [x] `.claude/rules/xslt-blocks.md` with `paths:` for the new packages; add it to the list in `CLAUDE.md`, update the
      `ViewMode` row in `architecture.md` and the Workbench part of `editor-groups.md` if it changed.
- [x] Full run: `./gradlew clean build`. Then start the application, open all bundled stylesheets one after another in
      Graphic, edit one, undo, and compare the text with the file on disk.
      (Run as the full test suite in four parts plus the quality gates; the walk through the stylesheets is
      `XsltBlockViewExamplesTest`.)
- [x] Report to the maintainer: what was built, what differs from spec and mock-ups and why, measured times, open points.

## Done means

1. Opening, viewing and closing any bundled stylesheet in Graphic leaves its text unchanged.
2. The losslessness test passes for all bundled stylesheets.
3. The `Fund` template of `Check_FundsXML_File.xslt` looks like mock-up 06, with these values for `FundsXML_422_Bond_Fund.xml`:
   Portfolio heading "Portfolio — 2021-11-30 (222 Positions)", loop "222 of 222", first position `ID_24347801`, share `3.10%`.
4. All guard tests, `AccessibilityAuditTest` and `ContrastTest` pass without new exceptions.
