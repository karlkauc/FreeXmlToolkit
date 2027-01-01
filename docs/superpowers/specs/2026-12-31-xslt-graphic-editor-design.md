# Graphical XSLT Editor — Design

**Date:** 2026-12-31
**Status:** Draft for the maintainer's approval. Decisions D1–D9 are proposals until then.
**Basis:** repository at `f729f3f` (2026-12-30), six mock-ups in
[`assets/2026-12-31-xslt-graphic-editor/`](assets/2026-12-31-xslt-graphic-editor/).
**Plan for phase 1:** [`2026-12-31-xslt-graphic-editor-phase1.md`](../plans/2026-12-31-xslt-graphic-editor-phase1.md)

## Summary

XSLT documents get a graphical view that shows a stylesheet as **blocks**: one row per output element, value, loop,
condition or variable, with the value it produces for a real input document next to it. The stylesheet text stays the
only model. Every edit in the block view is a small text edit, so formatting and comments survive and the Text view's
undo covers everything.

| Phase | Content | Mock-ups |
|---|---|---|
| 1 | Block view: read, navigate, edit, example values, drag from the input tree | 01, 02, 06 |
| 2a | Expression builder | 03 |
| 2b | Mapping to a target schema | 05 |
| 2c | Value tables, grouping, extract template, breakpoints and profile on blocks | 01c |
| 3 | Template map, AI proposals as blocks | 04 |

Each later phase gets its own spec (order settled on 2027-01-01, see D7). They are listed here so that phase 1 does not block them.

**Who it is for:** people who know XSLT and want to be faster, and business users without XSLT knowledge, both equally
(D7, settled on 2027-01-01).

## Mock-ups

Drawn with the values of `design-tokens.css` and `unified-shell.css`, as pictures, not with JavaFX controls. When a mock-up
and this text disagree, the text wins. Numbers in them are real results for `FundsXML_422_Bond_Fund.xml`. To measure, divide
pixels by the scale. `Portfolio-Report.xslt` and `PositionReport.xsd` are invented for the pictures.

| File | Scale | Binding for | Not binding |
|---|---|---|---|
| `01-blocks-loop-selected.png` | 1.25 | Header, palette, chips, example values, linked selection | Nested frames, Transform side panel, second output pane, XSLT pane |
| `01b-blocks-empty-value.png` | 1.25 | Warning for an empty value | as 01 |
| `01c-blocks-value-table.png` | 1.25 | A `choose` as one row with cases | The Inspector's value table is phase 2 |
| `02-drop-menu.png` | 1.5 | Drop menu | |
| `03-expression-builder.png` | 1.5 | | Phase 2 |
| `04-template-map.png` | 1.5 | | Phase 3 |
| `05-mapping.png` | 1.5 | | Phase 3 |
| `06-large-template.png` | 1.5 | The list: rows, indentation, loops, outline, scope line | |

In phase 1 the sub-switch shows **Blocks | Grid**, not the three entries of the mock-ups.

## Facts that shaped the design

Measured on the example stylesheets in `release/examples/xslt`, `xsl` and `xspec`: 46 files, 45 of them well-formed
(the 46th, `FundsXML_TechnicalReport.xsl`, was repaired with task 2).

| Fact | Consequence |
|---|---|
| 36 of 45 stylesheets have exactly one template | Blocks come first, the template map later |
| Value/text, condition, variable, loop and template instructions are 94 % of 3,005 `xsl:` elements | Five families cover nearly everything; the rest is shown as code (D8) |
| The largest template has 543 elements. The nesting depth has a median of 13 and a maximum of 17 | Nested frames do not work. A virtualised, indented list does (D4) |
| With the compaction rules below: at most about 360 rows and 14 levels | Folding, outline and a scope line are part of phase 1 |

Facts from the code:

| Fact | Where | Consequence |
|---|---|---|
| Graphic shows the XML grid for XSLT | `EditorTab.showViewMode` | It needs a new place (D2) |
| The CSV grid has no model of its own: it indexes the text and writes `replaceText` edits | `CsvGridView`, `EditorTab.ensureCsvGrid`, `refreshCsvGrid` | The pattern to follow (D1) |
| Format-preserving range edits exist | `service/xmledit/TextEdit`, `EditPlan` (`mergedRegion` = one undo step), `FormatPreservingMerge.indentUnit` | Reuse, no second edit type |
| A text change refreshes the shown structured view | `EditorTab.refreshStructuredFromText` | Needs a branch for blocks, as CSV has |
| Undo in a structured view asks `xmlEditorContext` first | `EditorHost.undoActive` / `redoActive` | Block view must go to `view.undo()` / `view.redo()` directly |
| The caret is mapped to an XML node only in the Text view | `EditorTab.resolveCaretXmlNode`, `applyCaretXmlNode` | Must also work for the block view, then the Inspector's XSLT sections work unchanged |
| A run that writes nothing to disk, with a time limit and restricted reads, exists | `XsltTransformationEngine.transformSandboxed`, `XsltSandbox` | Used for example values (D6) |
| Static errors are already placed at offsets while typing | `XsltLiveCheck`, `XsltDiagnostic.offset()` | Blocks only have to show them |
| `EditorHostXmlEditTest.xsltFamilyFileIsEditableViaInspectorPath` expects the grid | test | It selects the Grid sub-view first; its assertions stay |

### Checked before this design: example values

Example values need every expression evaluated in its real context, with variables, keys and functions. The idea is to
run a copy of the stylesheet with an `xsl:message` in front of each block that reports the block's value (D6). It was
tried in a throw-away script on the 44 stylesheets of `xslt/` and `xsl/` that are well-formed, with
`FundsXML_422_Bond_Fund.xml` (1.8 MB) as input:

- 43 produced the same output as without the probes. 42 were identical apart from timestamps, one also differed in
  `generate-id()` values.
- The extra time of these 43 was below half a second; the largest one (`Check_FundsXML_File.xslt`) has 276 probes and
  14,298 messages.
- One, `xpath_list.xslt`, takes 2.3 s without probes and did not finish within 45 s with them. Hence the limits in D6.
- Messages arrive in document order per loop pass, so values can be assigned to a pass.

That check used SaxonC-HE 13.1 from Python and inserted the probes into the DOM.

**Repeated in Java (task 1, 2026-12-31):** `ProbeFeasibilityTest`, Saxon-HE 12.10 through `transformSandboxed`, probes inserted
into the text, same input, limit 10 s. One JVM, timings are single runs on the development machine.

- 43 of 44 well-formed stylesheets give the same output and result documents as without probes, after normalising times and
  `generate-id()` values. `xpath_list.xslt` (2.6 s without probes) is stopped cleanly at the limit.
- 1,993 probes in total. The 43 files send 57,676 messages.
- Extra time: 1.4 s for `Check_FundsXML_File.xslt` (0.16 s without probes), at most 0.22 s for every other file.
- `Check_FundsXML_File.xslt` has 307 probes and 18,740 messages here, more than above: this check also has the probe per loop
  pass of D6 and one probe for each `when`.
- `xpath_list_reverse.xslt` sends no message with this input, so it proves only that the copy compiles and runs.
- Messages arrive pass by pass, in sort order, with `position()` and `last()`. A dynamic error inside a probe (a later `when`
  that is only valid because an earlier one did not match) does not stop the run.

**What the implementation must respect:**

1. A probe stands outside the element it reports on. It has to copy the namespace declarations and
   `xpath-default-namespace` of that element (`<xsl:when xmlns:xs="…" test="…">`). One undeclared prefix stops the whole copy
   from compiling.
2. `transformSandboxed` keeps the first 1,000 messages and only their text, so the attribute `b` of the probe is lost, and
   probes use up the room for the user's own messages. `XsltDebugMessageListener` also writes every message to the debug
   log. Probe messages must be taken out before they reach it.
3. `EditPlan` applies several insertions at the same offset in reverse order. Probes at one place must be one edit.
4. The output format has to be the declared one (`TransformRunner.detectXsltOutputFormat`). `FundsXML_to_JSON.xslt` fails
   when it is run as XML.
5. The limit of 20,000 messages (see Example values) is only just above what the largest example needs with a 222-position fund.

## Decisions

| # | Decision | Why | Rejected |
|---|---|---|---|
| D1 | The blocks are a projection of the text. An edit is an `EditPlan` applied as one `replaceTextRegion` | Nothing can be lost that was not touched; one undo history | A stylesheet model with a serializer; `XmlEditorContext` commands |
| D2 | Graphic keeps its place in the view switch. For XSLT it gets a sub-switch **Blocks \| Grid**. The last choice is remembered (`xslt.graphic.subview`). Until phase 1 is finished the default is the grid, then Blocks. Map and Mapping join the same switch in phase 3 | No new `ViewMode`; the grid stays one click away | Replacing the grid; a sixth segment in the main switch |
| D3 | Input tree and outline are a collapsible column **inside** the view | It must stay visible when the user opens another activity | Mock-up 01 shows them in the Transform side panel; this spec wins |
| D4 | One flat virtualised list with indentation. Loops tint their rows and draw a thicker guide line | Real templates are 14 levels deep | The nested frames of mock-up 01; mock-up 06 shows the binding layout |
| D5 | The result stays in the existing OUTPUT panel | It already has live preview, HTML preview and errors | The second output pane of mock-up 01 |
| D6 | Example values come from an instrumented copy in `transformSandboxed`, never from the user's text and never on the FX thread | Real context, no side effects on disk | Evaluating XPath outside the run (no `key()`, no variables from content) |
| D7 | Labels are plain words, the instruction name is in the tooltip and the Inspector | Fast to read, nothing hidden from people who know XSLT | Hiding XSLT terms completely |
| D8 | What has no block kind is a **code block**: shown, movable, editable as text, never rewritten | Any stylesheet can be opened | Refusing such stylesheets |
| D9 | Malformed text keeps the last good blocks, greyed and read-only, with the error and a link to the line | Typing in a split Text view passes through malformed states all the time | An empty view |

## Block model

New package `service/xslt/blocks`, without any JavaFX import.

- `XsltBlock`: kind, element name, character ranges (whole element, start tag, content, every attribute value), line,
  children. Offsets refer to one text revision.
- `XsltBlockTree`: the text, its blocks, the top-level declarations, the prefix bound to the XSLT namespace (it need
  not be `xsl`), or the parse error with offset.

| Kind | XSLT | Row shows | Icon | Colour family |
|---|---|---|---|---|
| `TEMPLATE`, `FUNCTION` | `template`, `function` | name or match, mode, priority | `bi-puzzle` | flow |
| `ELEMENT` | literal elements, `element` | name with `#id` and `.class` | `bi-code-slash`, `bi-table` for `table` | output |
| `TEXT` | text, `text` | the text | `bi-fonts` | output |
| `ATTRIBUTE` | `attribute` | name and value | `bi-at` | output |
| `VALUE` | `value-of`, `sequence`, `copy-of` with `select` | expression, format picture of a `format-number` call | `bi-braces` | value |
| `LOOP` | `for-each`, `iterate` | "For each", expression, sort keys, hit count | `bi-repeat` | flow |
| `GROUP` | `for-each-group` | expression and grouping key | `bi-collection` | flow |
| `CONDITION` | `if` | "If", test, whether it holds | `bi-signpost-split` | flow |
| `CHOICE` | `choose` with its branches | one row per branch, or a value table | `bi-signpost-split` | flow |
| `APPLY`, `CALL` | `apply-templates`, `call-template` | expression or name, parameters | `bi-puzzle` | flow |
| `VARIABLE`, `PARAM` | `variable`, `param`, `with-param` | `$name`, expression | `bi-box`, `bi-sliders` | variable |
| `KEY` | `key` | name, match, use | `bi-key` | variable |
| `CONTAINER` | other instructions that hold content: `copy`, `result-document`, `document`, `try`, `catch`, `map`, `map-entry`, `perform-sort`, `where-populated` | instruction name, main attribute, children as rows | `bi-braces-asterisk` | neutral |
| `COMMENT` | comments | heading for the outline, otherwise muted | `bi-chat-left-text` | neutral |
| `CODE` | everything else, and elements in unknown extension namespaces | first line of the source | `bi-terminal` | neutral |

`sort` and `on-empty`/`on-non-empty` belong to their parent's row. `when` and `otherwise` are branches of `CHOICE`.

Added with the parser (task 2), because the tree needs a kind for every element: `STYLESHEET` for the root
(`stylesheet`, `transform`, `package`), `BRANCH` for `when` and `otherwise`, `PART` for `sort`, `on-empty` and
`on-non-empty`. `value-of`, `sequence` and `copy-of` without `select` are `CONTAINER` when they have content, else `CODE`.
A `CODE` block has no child blocks. In the bundled examples only declarations (`output`, `mode`, `strip-space`,
`preserve-space`) are `CODE`: 78 of about 12,000 blocks.

### Row rules

`XsltBlockRows` turns a template into rows. The rules exist to keep real templates readable:

1. **Chains.** A literal element whose only content is one literal element shares its row: `div › table.positions-table`.
2. **Inline content.** A literal element that contains only text, values and inline literal elements is one row, with
   the text as text and the values as chips: `h3 Portfolio — [NavDate] ([count(Positions/Position)] Positions)`.
3. **Value table.** A `choose` whose tests all compare the same expression with a literal, and whose branches are text
   or one value, is one row with one chip per case (mock-up 01c).
4. **Folding.** Rows with children fold. A folded row summarises its content: header texts, or the number of elements.
5. **Opening state.** Templates above 80 rows open folded below the second level. The fold state is kept over edits by
   the block's path, and per file while the application runs.
6. **Outline.** Comments directly before a block of the first two levels become its headings.

**Settled with task 3.** Where mock-up 06 and the rules above differ, the rules hold. The rows of the `Fund` template are
the test file `src/test/resources/xslt/blocks/fund-template-rows.txt`.

- An element that starts with inline content keeps this start in its row, the rest gets rows below it
  (`td [Currency]` above `If …`). A single `apply-templates`, `call-template` or value table shares the row of its element.
- Elements show their id and their first class. Computed ones (`id="{…}"`) are left out.
- `details` with `summary` and `div` is no chain, because it has two children. The mock-up draws it as one.
- Comments that are no headings have rows. A heading has no row; it is only in the outline.
- Every folded row has a summary, loops and conditions too. The number counts the hidden elements (17 for
  `div.fund-header-bar`; the mock-up says 18).
- A `choose` that is no value table has no row of its own, only its branches do. Deleting all branches deletes it.
- `on-empty` and `on-non-empty` have rows of their own, because their content would be invisible in the parent's row.

- Measured with these rules, everything unfolded: at most 450 rows (`FundsXML_Rules_Check.xsl`) and 16 levels, not the 360
  and 14 estimated above. The virtualised list, folding and the outline cover it.

**Edits.** `XsltBlockRules` returns the reason of a blocked edit, `XsltBlockEdits` throws it when it was not asked.

- A new block gets lines of its own when its neighbour has them, else it stands in the same line without white space.
- New text is always written as `xsl:text`, so it never merges with the text beside it.
- A move does not change white space inside texts, attribute values and code, even if the lines then look out of line.
- Deleting the only content of an element leaves `<a/>`. An insert followed by a delete therefore gives back the original
  text except for an element that held nothing but line breaks before.
- A move is blocked when a prefix or the default namespace means something else at the target.
- Renaming a variable or template does not change the places that use it.

## The view

Mock-up 06 is binding for the list, mock-up 01 for header, palette and chips, mock-up 02 for the drop menu.

```
┌ header: [Blocks|Grid]  template ▾            example values from ‹ Position 1 of 5 › ┐
├ palette: Element · Text · Value · Loop · Condition · Apply templates · Variable · Code ┤
├ outline + input tree (collapsible) │ scope line: Fund › If FundDynamicData › For each … │
│                                    │ rows                                    example value│
└────────────────────────────────────┴─────────────────────────────────────────────────────┘
```

| Part | Specification |
|---|---|
| Header | Style class `fxt-grid-header`, as the CSV grid and the XML grid. Sub-switch from `fxt-seg` toggle buttons |
| Palette | Buttons with icon and text. A click inserts after the selected row, a drag inserts at the drop position |
| Row | 30 px high, `Typography.Density` applies. Indent 18 px per level with a 1 px guide line in `-fxt-border`. Icon tile 20 px, radius 6 |
| Loop body | Background `-fxt-wf-schema-bg` at reduced strength, guide line 2 px in `-fxt-wf-schema-border` |
| Selection | Background `-fxt-bg-subtle`, outline `-fxt-primary` |
| Expression chip | JetBrains Mono, tint by family. Long paths are shortened at the front (`…/Portfolios/Portfolio`), the tooltip has the full expression |
| Example value | Right-aligned, JetBrains Mono, one line, ellipsis. The full value is in the Inspector |
| Scope line | The ancestors of the first visible row, each a link |

Colour families use existing tokens. Colour is never the only signal: every kind also has an icon and a label.

| Family | Tokens |
|---|---|
| output | `-fxt-wf-workspace-bg/-border/-fg` |
| value | `-fxt-wf-signature-bg/-border/-fg` |
| flow | `-fxt-wf-schema-bg/-border/-fg` |
| variable | `-fxt-wf-transform-bg/-border/-fg` |
| neutral | `-fxt-wf-neutral-bg/-border/-fg` |

If `SemanticColorGuardTest` or the maintainer objects to workflow colours for block kinds, add `-fxt-block-*` aliases in
`design-tokens.css` with the same values. Do not use hex values in either case.

### Interaction

| Action | Result |
|---|---|
| Click / ↑ ↓ | Selects the row, moves the text caret to the start tag, updates the Inspector |
| ← → | Folds and unfolds, then moves to parent or first child |
| Enter, F2, double-click on a chip | Edits the expression in place with the existing XPath completion |
| Delete, Ctrl+D, Alt+↑ ↓ | Deletes, duplicates, moves among siblings |
| Ctrl+Shift+E | Opens **Wrap in…** for the selected blocks: loop, condition, element. Not Ctrl+Shift+L: in the grid that is the filter row |
| Ctrl+Z / Ctrl+Y | The editor's own undo and redo |
| Ctrl+F | Searches names, expressions, text and comments (`XmlSearchTarget`) |
| Drag a row | Moves it. Impossible targets show no insertion line |
| Drag an input node onto a row | Opens the drop menu: loop with row, own template, groups, count (mock-up 02) |
| Switch to Text / Tree | Keeps the place through `ViewAnchor` |

### States

| State | Shown |
|---|---|
| No input document | Blocks without values. The input column offers **Choose input…** (the Transform panel's choice) |
| Values are being computed | The old values stay, muted; a small progress sign in the header |
| Run failed, or a limit was reached | Values collected so far. The header says why and links to the PROBLEMS or OUTPUT panel |
| Expression without a hit | Warning icon and "no match" beside the chip, value "(empty)" |
| Value empty in some passes | "1 of 5 empty" |
| Static error in a block | Error icon in the row, message in the tooltip and in PROBLEMS |
| Empty stylesheet | Placeholder with **Add template for the root** |
| Malformed text | D9 |

### Texts

Source texts in English, German in `messages_de.properties`. German labels must not depend on the grammatical gender of
an element name: "Für jedes" + chip, not "Für jede Position" as in the mock-ups.

| English | German | English | German |
|---|---|---|---|
| Blocks | Bausteine | Condition | Bedingung |
| Outline | Gliederung | Apply templates | Template anwenden |
| Input | Eingabe | Variable | Variable |
| Value | Wert | XSLT code | XSLT-Code |
| Loop | Schleife | no match | ohne Treffer |
| For each | Für jedes | {0} of {1} empty | {0} von {1} leer |
| If / Else if / Otherwise | Wenn / Sonst wenn / Sonst | Example values from | Beispielwerte aus |

## Example values

`ExampleValueRunner` takes stylesheet text, input text, parameters and block tree, and returns values per block and pass.

- **Probe:** `<xsl:message><p xmlns="urn:fxt:probe" b="17" …>…</p></xsl:message>`, inserted before the block's start tag
  on the same line, so line numbers in errors stay right. Variables are probed after their declaration, conditions
  before `if` / `choose` with each test, loops with their count and with one probe per pass after `sort`.
- **Inside `xsl:function`** there is no context item: no position and no path there.
- **The user's own messages** are passed on unchanged. Probe messages are recognised by namespace and never shown.
- **Limits:** 5 s, 20,000 probe messages, 200 passes kept per loop, 200 characters per value. When a limit is reached the
  run stops and what was collected is shown.
- **When it runs:** 600 ms after the last change of stylesheet, input or parameters, only while the view is visible, and
  only when `XsltLiveCheck` reports no error. A newer request replaces a running one.
- **Setting:** `xslt.blocks.exampleValues`, default on, also switchable in the header.
- **Reads:** the folders of the stylesheet and the input. Nothing is written, no network.

## Rules for generated XSLT

- General comparisons (`=`, `<=`, `>=`), not value comparisons (`eq`, `le`, `ge`): `TotalPercentage ge $minShare` fails with
  `XPTY0004` on untyped input, `>=` works.
- The stylesheet's own prefix and indentation (`FormatPreservingMerge.indentUnit`), the quote character already used.
- `&`, `<` and the quote character are escaped in attribute values.
- Insertions respect the content model: `param` first in a template, `sort` first in a loop, attributes before children,
  `when` and `otherwise` only in `choose`. `XsltBlockRules` answers with a reason, like `EditCheck`.

**Settled with task 4.**

- The scope line shows the blocks around the first visible row, as the table says; mock-up 06 shows those of the selection.
  Its first link selects the template itself.
- The template selector stands in the place of the title, with the icon of a template before it.
- In the scope "Stylesheet" templates open folded. An empty stylesheet shows a text; "Add template" comes with the edits.
- Malformed text keeps the last blocks, greyed, and nothing can be selected in the text from them: their places belong to
  another text. An emptied document forgets the stylesheet.
- Folded rows, scope and selection are found again after an edit by their place in the text, else by their place in the
  structure.
- `-fxt-wf-signature-fg` is slightly darker in the light theme: value chips had a contrast of 4.3 instead of 4.5.
- Measured (`XsltBlocksPerfBenchmark`, software rendering): opening the largest example takes 70 to 110 ms, about as long as
  the grid. **The first time after the start it takes 250 to 750 ms**, because classes and styles are loaded (the grid: about
  150 ms). An edit takes about 50 ms.

**Settled with task 5.**

- Enter edits the first expression or text of a row, else its name. Tab goes through all values of the row. A click on a chip
  selects its block, so that Delete or the palette work on that block and not on the row.
- Escape in a new block leaves it with its default value; Ctrl+Z takes it away. A new code block is typed first and inserted on
  Enter: malformed source stays in the field, with the reason.
- An expression with a mistake can be written. A name or source the stylesheet cannot hold cannot, and the field says why.
- A comment that is a heading of the outline moves with its block.
- "Else if" and "Otherwise" are in the context menu where they fit, not in the palette. In the scope "Stylesheet" the menu
  offers a template.
- A new text is written as `xsl:text`, so that the line breaks around it are not output.
- Dragging: the upper and lower quarter of a row mean before and after, the middle means into. For rows that cannot hold
  blocks it is half and half.
- XPath fields offer the names of the first open XML document up to 5 million characters; the input of the Transform panel
  follows with task 6.
- The subject of a value table cannot be edited in the row (not part of phase 1).

**Settled with task 6.**

- The overload takes a predicate instead of a consumer: a message it accepts belongs to a probe, all others are the user's.
- A probe only says that a pass begins. Its end is seen from the next probe of the caller, because a probe at the end of a
  template would undo Saxon's tail calls and a deep recursion would overflow the stack.
- Kept are 200 passes per loop within one pass around it, 1000 per loop in all, and 20,000 values. The counts ("5×",
  "no match", "1 of 2 empty") cover every pass, kept or not. Inputs above 20 million characters give no values.
- An error of the stylesheet is noticed by the run itself, not by `XsltLiveCheck`, which reports later than the pause of
  600 ms. The last values stay, grey, and a link in the header leads to the line. OUTPUT belongs to the user's own runs.
- A run that computes one long expression cannot be stopped. The view stops waiting after 7 seconds, and at most three such
  runs go on at the same time.
- Without an input in the Transform panel the first open XML document becomes its input. Without one the header offers to
  choose a file.
- Values are computed only while the blocks are visible. The switch in the header is remembered (`xslt.blocks.exampleValues`).
- A row with text and values shows both as the output has them ("Portfolio — 2021-11-30 (222 Positions)"); where the element
  holds anything else, the values stand beside each other.
- Global variables with only a `select` have no value: a probe has no place there.
- The total before a filter ("5 of 222" in the mock-up) is not shown; the text of this spec asks for the hits only.

**Settled with task 7.**

- The input tree stands below the outline in the left column, which is 240 px wide instead of 200, and folds away with it.
  It uses the input of the example values, up to 20 million characters and 5,000 different places, and is read once per
  text of the input. It is there without example values too.
- Leaves show their first value; the count is shown for what repeats inside one parent. In a narrow column the name comes
  first, and a shortened chain keeps its last name.
- The dot follows the expressions through paths, conditions and simple variables. A `*` uses everything it selects, so in
  `Check_FundsXML_File.xslt` nearly every node has a dot. `key()` and called templates are not followed.
- A path is relative where the context is known and shares more than the root element with the node; else it starts at the
  root. In an `xsl:function` outside a loop nothing can be dropped: there is no context item.
- The row follows the place: `tr` with `td` in a table, `li` in a list, else `p`. Columns are leaves of the node and of
  its children that do not repeat, 12 at most; the first four that have a value are ticked.
- Groups are offered by a value that most nodes have, that is no number, and that has few different values.
- "Own template" writes the call and the template in one step, and only the call when a template for that name exists.
- The same menu opens with Enter or from the context menu of the tree: dragging has a keyboard alternative.

**Settled with task 8.**

- Graphic opens the blocks by default. The switch is remembered (`xslt.graphic.subview`).
- `XsltBlockViewExamplesTest` opens every bundled stylesheet as blocks, deletes a block, undoes it and compares with the file,
  and checks the values of the `Fund` template named under "Done means" in the plan.
- Measured with the finished view (software rendering): opening the largest example takes 90 ms (median; 380 ms the first
  time after the start), an edit 36 ms (76 ms at most).
- Not as in mock-up 06: a loop shows "222×" instead of "222 of 222"; the line above the rows names the blocks around the
  first visible row; the switch has no map and no mapping, which are not part of phase 1.

## Accessibility and limits

- Every row is reachable by keyboard and has an accessible text of label, expression and value.
- `AccessibilityAuditTest` and `ContrastTest` cover the view in light and dark.
- The view is built for stylesheets up to 2 MB (the limit of `XsltLiveCheck`). Above that, Graphic opens the grid and says why.
- Target: the largest example is parsed and shown in under 100 ms, an edit is visible in under 50 ms.

## Not part of phase 1

Expression builder, filter and sort fields in the Inspector, value table editing, grouping dialog, extract template,
breakpoints and profile on blocks, template map, mapping, AI, editing several modules in one view, streaming
stylesheets, packages.

## Open points for the maintainer

1. **D2:** settled on 2026-12-31: Graphic keeps opening the grid until phase 1 is finished. Done with task 8: Blocks is the default.
2. **D7:** settled on 2027-01-01: both audiences count equally. Labels stay plain words with the instruction name in the
   tooltip and the Inspector. Order from here on: the expression builder first (business users need it instead of
   typing XPath, mapping builds on it), then mapping, then the rest of phase 2 (value tables, grouping, extract template,
   breakpoints and profile).
3. Done with task 2: `release/examples/xsl/FundsXML_TechnicalReport.xsl` was not well-formed (line 462) and is repaired.
