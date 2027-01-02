---
paths:
  - "src/**/service/xslt/blocks/**"
  - "src/**/XsltBlock*"
  - "src/**/XsltInputTree*"
  - "src/**/InputDrop*"
  - "src/**/XsltGraphicPreferences*"
  - "docs/guides/transform-query/xslt-blocks.md"
---

# XSLT as blocks (Graphic view of stylesheets)

Design and what was settled per task: `docs/superpowers/specs/2026-12-31-xslt-graphic-editor-design.md`. User docs:
`docs/guides/transform-query/xslt-blocks.md`.

**The text is the only model.** `XsltBlockParser.parse` (own scanner, exact offsets, never throws: `XsltBlockTree.error`) →
`XsltBlockRows` / `XsltBlockViewState` (visible rows, folding, scope, found again after an edit) → `XsltBlockView`. Every
edit is an `EditPlan` of text edits (`XsltBlockEdits.insert / insertBoth / …`), applied by `EditorTab` as one undo step; ask
`XsltBlockRules` first (reason or empty). Never serialize the tree. `XsltBlockEditsLosslessTest` runs over all
bundled stylesheets. Above 256 KB the text is scanned on a worker, above 2 MB Graphic opens the grid.

**UI** (`controls/shell/editor/`): `XsltBlockView` (FXML; rows drawn by `XsltBlockCell`), `XsltBlockEditing` (all actions, open
field `XsltBlockFieldEditor`), `XsltBlockDragging` + pure `XsltBlockDrop` (places), `XsltBlockMenu`, `XsltNewBlock` (palette).
`XsltGraphicPreferences`: `xslt.graphic.subview` (`blocks` default / `grid`), `xslt.blocks.outline`, `xslt.blocks.exampleValues`.
Tests that need the grid of a stylesheet set the first one to `grid`.

**Example values** (`service/xslt/blocks/values/`): `ProbeInstrumenter` puts `xsl:message` probes on the lines of the blocks (never
where they change the result: no probe at the end of a template, none in functions with a context), `ExampleValueRunner` runs
the copy in the sandbox (5 s), `ProbeCollector` keeps ≤ 200 passes per loop. `XsltBlockValues` (one per view) decides when:
600 ms after a change, only while seen, ≤ 3 runs at once. Values are document content: never in logs or telemetry.

**Input** (`service/xslt/blocks/input/`): `InputStructure` (StAX, ≤ 5,000 places), `InputPaths` (follows the expressions with
`InputExpression`: used places, context of a block, relative path; unknown context → path from the root), `InputDrop` (choices,
columns, edit). `XsltInputTree` shows it, `InputDropMenu` asks; Enter in the tree is the keyboard way. The structure is read by
`XsltBlockValues`, also with the values switched off.

**Expression builder** (phase 2a, design `docs/superpowers/specs/2027-01-01-xslt-expression-builder-design.md`; documentation to come),
`service/xslt/blocks/expression/`: `ValueExpression.read` = a chain of `ExpressionStep`s (one `Source`, then `Change`s), never
throws (unknown → `Formula`). Each step keeps the text around its input, so an unchanged expression is written back character
by character. `ConditionExpression.read` = rows joined by all / any, one level of groups; filters of a path are the steps
`Where` (its text is read as a condition) and `Pick`. `BundledExpressionsTest` checks both on all bundled stylesheets and pins
the share without a formula. Values per step: `ExampleValueRunner.runSteps` → `StepValues` (probes at the place of one block,
each in its own `xsl:try`; the first expression that does not compile ends the list).
`StepCatalog` = what can be added (`Offer`, `blocked`, `create`), `ExpressionScope` = variables, keys and functions at a block,
`DecimalFormats` = declared formats + `declare` (format and value are one edit = one undo step), `NumberPicture` = decimals and
thousands of a picture. UI: `ExpressionBuilderDialog` (opened non-blocking by `XsltBlockEditing.build`: button / Ctrl+Enter in
the field, row menu "Edit expression…"; `XsltBlockField.form` = VALUE, CONDITION (`test`) or SELECTION) → `ExpressionStepsPane` (cards, offers, inline
pickers) → `ExpressionStepFields` (fields per step, tells every change through its `Context`); `ExpressionStepRuns` runs off
the FX thread, shares worker and limits with `XsltBlockValues`, newest request wins. Values are document content: never log
them. The dialog talks to its form through `ExpressionForm` (`probes` / `showValues`): `ExpressionStepsPane` or, for a condition,
`ConditionRowsPane` (also the fields of `Where`; operators and what is typed ↔ argument in `ConditionCatalog`). `ExpressionPlaces` =
the input as seen from the expression or its filter: place picker, few different values. Keys: `ExpressionBuilderDialog.installKeys`
(Enter presses the focused button, Ctrl+Enter applies), `ExpressionPlaces.closeOnEscape` for lists opened in the dialog; whatever
rebuilds fields gives the focus back. New fields need an accessible name, in rows with the row (`named`). Pictures:
`ExpressionBuilderDocScreenshotGenerator`. Test seam `XsltBlockEditing.builder()`; test `ExpressionBuilderDialogTest`.
