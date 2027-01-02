# Expression builder for XSLT blocks (phase 2a)

**Date:** 2027-01-01
**Status:** approved on 2027-01-01, tasks 1 to 6 done
**Basis:** `2026-12-31-xslt-graphic-editor-design.md` (phase 1, on `main`), mock-up
`assets/2026-12-31-xslt-graphic-editor/03-expression-builder.png`

## Goal

A person without XPath knowledge builds the expression of a value, a condition or a loop from steps and sees after every
step what it gives with their own document. A person who knows XPath switches to the text at any time and loses nothing.
The steps are also what the mapping (phase 2b) puts on its connections.

## What real expressions look like

Counted in the 55 stylesheets shipped with the application and its examples (3,506 expressions in `select`, `test`, `use`,
`group-by` and attribute value templates):

| Form | Share | Example |
|---|---|---|
| Path | 42.1 % | `Identifiers/ISIN` |
| One function call | 20.3 % | `count($positions)` |
| One comparison | 10.7 % | `count(//Position[not(TotalValue)]) = 0` |
| Nested function calls | 9.0 % | `format-number(sum($eq/TotalValue/Amount), '#,##0.00')` |
| Path with a filter | 4.6 % | `Portfolio[1]/Positions/Position` |
| Path with calls inside | 3.6 % | `$positions[xs:decimal(TotalPercentage) ge 10]` |
| `and` / `or` | 2.6 % | `$type = 'BO' or $type = 'BD'` |
| `if … then … else` | 2.4 % | `if ($nav > 0) then … else 0` |
| Everything else | 4.7 % | arithmetic, literals, joined text, `for`, several operators |

Consequences: field, comparison and a chain of functions cover most of it; a general formula editor is not needed. The
most used functions are `count`, `not`, `format-number`, `key`, `position`, `sum`, `string`, `exists`. Conditions are
about a fifth of all expressions, so they need a form of their own and not only the chain of the mock-up.

## Decisions

| # | Decision | Why | Rejected |
|---|---|---|---|
| E1 | The text of the expression stays the only model. Steps are read from it and written back into it | Same rule as D1; no second truth, one undo step | Storing steps in comments or extension attributes |
| E2 | What the builder cannot read is one step **Formula** that holds the text unchanged. Steps can follow it | Any expression opens, nothing is rewritten | Refusing; rewriting into an equivalent form |
| E3 | Opening and applying without a change leaves the text identical, including spaces and quotes. A change rewrites only the steps concerned | Diffs stay small, trust | Normalising on open |
| E4 | Three forms, chosen by the place: **Value** (chain of steps), **Condition** (rows with all / any), **Selection** (path, filters, for loops) | A chain does not fit a condition | One form for everything |
| E5 | The builder is a dialog, as in the mock-up. The field in the row stays for quick changes and gets a button that opens it | Needs room for steps and the table of results | A pane in the Inspector |
| E6 | Results come from the run that also gives the example values, with one more probe per step | Real context: variables, `key()`, `current()` | Evaluating the steps on their own |
| E7 | General comparisons only (`=`, `>=`), as in phase 1 | `ge` fails on untyped input | |

## The three forms

### Value

| Step | Writes | Notes |
|---|---|---|
| Field | `TotalPercentage`, relative to the block | Chosen from the input tree (`InputPaths` gives the relative path) |
| Variable or parameter | `$name` | Only those visible at the block |
| Fixed text, number | `'…'`, `5` | |
| Count, sum, average, smallest, largest | `count(…)`, `sum(…)` … | Offered first when the field occurs several times |
| Replace when empty | `if (X != '') then X else '–'` | X is repeated, so offered only for a field or variable |
| First one available | `(X, Title, 'N/A')[1]` | Added with task 1. An empty element counts as available |
| Calculate | `X * 100`, `X div Y` | Brackets are set where needed |
| Format number | `format-number(X, '0,00', 'de')` | See "Number formats" |
| Format date | `format-date(xs:date(X), '[D01].[M01].[Y0001]')` | Patterns as examples, not as codes |
| Add text before / after | `X \|\| ' %'` | `concat(…)` when the stylesheet has `version="1.0"` |
| Look up | `key('asset-by-id', X)/Name` | Offers the keys the stylesheet declares |
| Text functions | `upper-case`, `normalize-space`, `substring` … | |
| All functions… | any function of `FunctionCatalog`, and those the stylesheet declares | One field per further parameter |
| Only where | `X[Share > 5]` | The rows of the condition |
| First, last, number | `(X)[1]` | See "Settled with task 2" |
| Formula | the text as it is | E2 |

### Condition

Rows `[field] [is / is not / greater / at least / less / at most / contains / is empty / exists] [value]`, joined by
**all** or **any**. One level of groups: a row may be a group with the other word. Deeper nesting is a Formula row.
For a field with few different values in the document, the value field offers them.

### Selection

Path, then filters in the rows of the condition, then "first / last / number". Sort keys stay in the row of the loop.

## Number formats

`'0,00'` with a decimal comma works only with a declared `xsl:decimal-format`. When the chosen format needs one:

- a matching declaration exists: it is used, whatever its name;
- none exists: applying adds `<xsl:decimal-format name="de" decimal-separator="," grouping-separator="."/>` behind the
  last top-level declaration of its kind, in the **same** undo step, and the dialog says so before;
- the name is taken with other characters: `de-2` and so on.

## Results

- Under every step stands its value for the chosen pass, in the table the result for the first 200 passes. Columns: a name
  for the pass (as in the header of the block view), the field, the result.
- The status line says "Valid for all 222 positions", "3 of 222 are empty" or the error with the step that causes it. An
  error in a step does not hide the values of the steps before it.
- `NaN` counts as a problem, with the offer to add **Replace when empty** before the step.
- Without an input document the builder works without values and offers **Choose input…**.
- Runs start 400 ms after a change; a newer one replaces a running one. Limits as in phase 1: 5 s, sandbox, 200 passes.
  Values never go into logs or telemetry.
- Large numbers: XPath writes calculated values from one million on with an exponent (`1.2E7`). The builder then offers
  **Format number**; it does not add it by itself.

## Opening and applying

| Entry point | Opens |
|---|---|
| Button at the end of the open field in a row; Ctrl+Enter in the field | The form for this field |
| Menu of a row, **Edit expression…** | The main expression of the row |
| New value block from the palette | The field, as now; the button is there |
| Input tree, drop as a value | As now; no dialog in between |

**Apply** writes one `EditPlan` and is one undo step. While the dialog is open the stylesheet can change only through other
windows; if its text is no longer the one the dialog was opened with, Apply says so and keeps the dialog open. An
expression with a mistake can be applied, as in the field, after a warning.

## Structure

`service/xslt/blocks/expression/`, without JavaFX:

- `ValueExpression`: the chain of steps, with insert, change, remove and the expression after every step.
- `ExpressionReader`: text → steps or condition rows, each with the text on both sides of its input. Never throws.
- `ExpressionStep` (sealed) and `ConditionRow`: what was read.
- `ExpressionWriter`: changes → text; unchanged parts are copied from the source by range (E3).
- `StepCatalog`: the steps, where they fit and their defaults. Functions come from `FunctionCatalog`.
- `DecimalFormats`: declared formats and the edit that adds one.

`ProbeInstrumenter` gets a list of extra expressions for one block. UI in `controls/shell/editor/`:
`ExpressionBuilderDialog` (FXML, `DialogHelper`), `ExpressionStepsPane`, `ConditionRowsPane`. Steps are reachable by keyboard:
arrow keys move between them, Delete removes one, Enter opens its fields.

`ExpressionText` (labels in the rows) keeps its job. The reader replaces its `format` and `comparison` only if the row
texts stay the same (`fund-template-rows.txt`).

## Tests that decide

1. **Nothing is lost:** every expression of the bundled stylesheets is read and written back unchanged, character by
   character (3,506 cases).
2. **Same meaning:** for a sample of every form, a step is changed and changed back; the text is the original one.
3. **Coverage:** the share of expressions without a Formula step is measured in task 1 and then pinned as a minimum. The
   target is 80 %; if the reader stays below, we talk before the UI is built.
4. Writing is checked by compiling with Saxon, for `version="1.0"` and `"3.0"`, with untyped input and with empty fields.
5. Applying with a new decimal format is one undo step.
6. A business user's path as a UI test: take a field, format it with a comma, add " %", apply, without typing XPath.

## Order

| Task | Content |
|---|---|
| 1 | Reader and writer for values, coverage measured, tests 1 to 3 |
| 2 | Conditions and selections |
| 3 | Values per step (probes) |
| 4 | Dialog for values, entry points, number formats |
| 5 | Dialog for conditions and selections |
| 6 | Keyboard, accessibility, German texts, documentation with pictures |

## Not part of this phase

`for`, `let`, `some`, `every`, maps and arrays as steps (they are a Formula); match patterns; value tables;
building a `choose`; AI proposals; XQuery and Schematron expressions, although the reader knows nothing of XSLT and could
serve them later.

## Settled on approval (2027-01-01)

1. **E5:** a dialog.
2. **Replace when empty** writes `if (X != '') then X else '–'`. For an element that occurs several times the test is true as
   soon as one is not empty, so the step is then offered only after "first" or a summary such as `count`.
3. **Formats offered first:** German and English numbers, `31.12.2026`, `2026-12-31`.

**Settled with task 1.**

- A step keeps the text before and after its input. So nothing has to be compared on writing: what was not changed is the
  same text, including brackets and comments. Brackets are added only where a change needs them.
- Measured on the values (without `test`, 2,875 expressions): 77.6 % without a Formula step at first, 81.5 % with the step
  **First one available**, which the bundled stylesheets write more than a hundred times. The test pins 80 %.
- What is left: calls of the stylesheet's own functions (the largest group, about 250), comparisons and `and` / `or` used as
  a value, `if` with a real condition, unions (`a | b`), sequences.
- **Replace when empty** tests `string(X) != ''` for everything that is no path, because a number cannot be compared with a
  text.
- A join is one step with texts before and after the value, not one step per text.

**Settled with task 2.**

- Functions of the stylesheet are steps, too. Their value is the first argument that is no fixed text, because the first one
  is often a name (`my:fact('PK.01', $row)`).
- Selection is no reader of its own. Filters and places are steps (`Only where`, `First`), so `count($positions[Share > 5])`
  shows how many there are, how many are left and the count.
- **First of all or of every parent:** `Fund/Position[1]` is the first position of every fund. The step says which one is
  meant; "first of all" writes `(Fund/Position)[1]`.
- **Is empty** writes `not(X != '')`, which also holds when the element is missing. `X = ''` does not, so it is read as
  "is" with an empty text.
- **Is not** is the negated row, `not(X = 'a')`, which also holds without a value. `!=` does not; it is read as it is and
  kept until the row is changed.
- Measured: 86.5 % of the values and 98.7 % of 892 conditions (every `test` and every filter) need no Formula. A row that
  only shows a call which is itself true or false counts as shown. The test pins 85 % and 80 %.

**Settled with task 3.**

- `ExampleValueRunner.runSteps(request, block, expressions, stop)` → `StepValues`. The expressions run at the place of the
  block, so they see its variables, its context and its namespaces. Possible places: an instruction with an expression, a
  branch, a parameter, and a `sort`, whose expressions run in every pass of its loop.
- Only the builder's expressions are reported, and the values around them that name a pass. The name is the first value that
  differs between the passes: a variable with the same text everywhere names nothing.
- An error while a step is calculated (`xs:decimal('')`) is the value of that step in that pass. It hides no other step and
  no other pass, because every expression has its own `xsl:try`.
- An expression that does not compile ends the list: the steps before it keep their values, and `mistake` says what is wrong.
  Syntax is checked before the run. What only the stylesheet knows (an unknown variable) is found by leaving out the last
  expression until the copy compiles.
- `results` counts over all passes, also those after the 200th, for "3 of 222 are empty".

**Settled with task 4.**

- The builder opens for everything that gives a value: `value-of`, `copy-of`, `sequence`, variables, parameters, sort keys and
  the keys of groups. Conditions and what a loop or a template works on wait for task 5.
- Keys of groups have no example values: they are not evaluated at the place of their block. Only their syntax is checked.
- The expression stands below the steps all the time and is read-only there. **XPath** makes it editable; back in **Steps** it
  is read again.
- A number format with comma needs a `decimal-format`. The dialog says before Apply that it will be added; an existing one
  with the same characters is used.
- The status line says the most serious thing: a mistake, a step that fails, NaN, empty results, else "Valid for all n
  positions". Where a step gets an empty value and gives NaN or an error, one click inserts "Replace when empty" with 0.
- Enter on a step opens its fields, Left and Right move, Delete removes.

**Settled with task 5.**

- The builder opens for every expression. `test` shows the rows of a condition; `select` of a loop, of groups and of applied
  templates shows the chain with only "Only where" and "One of several" offered (and all functions); the rest stays as it was.
- The rows are one pane (`ConditionRowsPane`), used for a condition, for a group in it and for the step "Only where".
- A condition shows per row what the field holds and whether the row applies, in the chosen pass. In "Only where" it does not:
  there a row is asked once per item, and the chain already shows how many are left.
- What is typed is text. It becomes a number only after greater, at least, less and at most, because 10 is less than 9 as text.
  A decimal comma is accepted. "Is one of" takes a list with commas.
- A field with 2 to 15 different values in the input offers them; those of the field typed in the row, seen from the filter.
- An error in one row is no error of the condition as long as the whole gives an answer: an earlier row may guard it. A row that
  does not compile ends the values of the rows after it.
- Groups have one level, so a group has no "Add Group".

**Settled with task 6.**

- Enter presses the button or opens the list it is on and applies only from a field. Ctrl+Enter applies from everywhere, but
  a key held down does not pass the warning. Tab leaves the XPath text, unless it takes a suggestion.
- Escape empties the search field of an opened input or function list, then closes the list, then the dialog.
- The keyboard never gets lost: it starts at the last step or the first field, and goes back to what opened a list, to the
  step before a removed one and to the same field when the fields are built again.
- For a screen reader a step is named with its value, and a part of a row with its row ("Condition 2.1: Field"); the value of
  a row is the help text of its field. The status line is the help text of Apply and of the table, because JavaFX has no live
  regions.
