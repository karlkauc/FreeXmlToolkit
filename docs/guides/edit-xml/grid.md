---
description: The Grid view shows repeating XML elements as editable tables, with sorting, filters, formulas, entry helpers and paste from spreadsheets.
---

# Grid view

The **Graphic** view of an XML or JSON document is an editable grid: nested blocks for containers, repeating elements as tables, inline editing, drag & drop and search. Switch to it with the **Graphic** button of the view switch in the editor toolbar.

<!-- video: xml-grid -->

The grid can be exported as PNG, SVG or PDF, or copied as an image, with all its rows as currently expanded (**File → Export View…**, **Edit → Copy View as Image**, or the grid's context menu) - see [Exporting a Graphical View](../../get-started/workspace-tour.md#export-view).

This page describes the grid for XML-instance documents (XML, XSLT, Schematron). JSON documents
get the same grid; what differs is on the [JSON grid](../json-grid.md) page.

![An XML document in the Graphic (grid) view, everything expanded](../../img/unified-shell-xml-grid.png)

## Before you start

- An XML, XSLT or Schematron document open in the editor; switch to the **Graphic** view.
- Typed editors and the entry helpers (in the Properties pane) need a bound XSD.

## How the grid is laid out

### Header strip

A **header strip** at the top reads *"Grid view · nested · repeating elements as embedded
grids"* and offers the **zoom pill** (`− 100% +`), **Optimal widths**, the **Wrap** toggle,
**Expand all** / **Collapse all**, and a **⋯** menu with the cell-height limit. In a narrow
editor column the strip first drops its subtitle and shows the tool buttons as icons only
(hover for their names); narrower still, only the title icon, the zoom pill and **⋯** remain,
and **Optimal widths**, **Wrap** and **Expand all** / **Collapse all**
become entries of the **⋯** menu, so every action stays reachable.

### Nested containers

Every element is a row with a **name cell** (expand arrow, type icon,
bold name) and, to its right, either its **value cell** or the **block** of its children. A
child block is docked at the parent's value column, so the structure reads as nested boxes;
an expanded container's name cell spans its whole child block. Each block has its own
name-column width (the widest name in it).

### Type icons

`<>` element, `=` attribute, `Abc` text, `[ ]` CDATA, `<!`
comment, `<?` processing instruction. Colours come from the application theme (light/dark).

### Attributes always show

**Attributes always show** as `=` rows directly beneath their element - also while the
element itself is collapsed.

### Collapsed containers show a grey one-line preview

**Collapsed containers show a grey one-line preview** of their content (the markup without
whitespace, cut off with "…"); hovering the preview shows a longer excerpt as a tooltip.

### Counts

A container's name is followed by its child count `(n)`; a repeating group shows
the number of its members and a small table glyph.

### Nothing is cut off

Values take the width their content needs; long values **wrap** onto
further lines (the row grows). Very wide content is reached with the horizontal scrollbar
(Shift+wheel).

### Scroll header

While you scroll through a long element, a bar at the top shows the
path of containers you are inside (`root › section › body`); click one to select it and
scroll back to its start.

## Zoom, widths and wrapping

### Zoom

**Zoom** the whole grid - text, rows, icons and embedded tables - with **Ctrl+mouse wheel**,
**Ctrl +** / **Ctrl −** (10 % steps, 50-300 %) or the `−`/`+` buttons; **Ctrl 0** or a
click on the percentage resets to 100 %. The zoom factor is remembered across files, XML
and JSON grids and restarts.

### Column widths

Name columns and table columns size themselves to their content. Drag
the hairline between a name column and its values (or a column separator in a table's
header row) to resize it - text re-wraps to the new width - and **double-click the line**
to return to automatic sizing. Each nested block has its own name-column width. **Optimal
widths** in the header resets every column at once. Dragged widths survive edits and undo.

### Wrap

**Wrap** (header toggle, remembered across restarts) switches word wrap off: every value
stays on one line and the grid grows to the right instead. The **⋯** menu limits the
**cell height** to 3, 6 or 12 lines (longer values end with "…"), also remembered.

### Cell colours

**Settings → Editor → GRID TABLE COLOURS** sets your own colours for table
headers, missing cells, the selection and the focus frame - separately for the light and the
dark theme (switch the theme to set the other one). Open grids repaint at once; switching the
option off returns to the theme colours.

### Split view

The header's **⋯** menu splits the grid *top / bottom* or *side by side* into
two views of the same document; each scrolls, expands and selects on its own, and an edit in
one appears in the other at once. *Single view* closes the second one.

## Tables of repeating elements

### Repeating elements

**Repeating elements** (two or more siblings with the same name) are rendered as an
**embedded table beside the group's name cell**: one row per element (numbered in the
first column), one column per attribute (`=`) and child element (`<>`). Click the small
**arrow at the right of a column header** to **sort** the group (also: **Sort Column** in the
context menu); numbers, dates and text are recognised, and one **Undo** restores the order.
After a sort the table stays expanded, and stays selected if it was. A
table of 20,000 rows or more is sorted in the background: the grid stays usable (wait cursor),
and an edit made meanwhile makes the sort start again from the new state. Cells with nested
structure expand inline. **Right-click a cell** that is an
element of its own (e.g. `Identifiers` of an `Asset` row): the node actions of the context menu
(Add Child Element / Attribute, Rename, Copy, Delete, Move, …) act on that element; whole-row
actions are in the **Table** submenu (**Insert Row Before/After**, **Append Row**, **Delete Row**).

### Every node looks like a root node, at any depth

An opened table cell shows its content as
a grid of its own: expandable rows, blocks and - for repeating children - a **table again**
(or numbered rows `<1>`, `<2>`, … after a click on the table glyph), whose cells open the same
way, however deep tables and rows are nested. A column with several children of one name
(e.g. four `Position`s of a `Waehrung`) is one cell (`4 × <Position>`) holding them all.
Rows inside cells are selected, edited (double-click), expanded and navigated with the arrow
keys like any other row (**Left** at the top of a cell's grid returns to the cell); tables
inside cells sort, flip and edit like the outer ones. Hover, the name-column separators of
blocks, column handles and column drags of tables, **Optimal widths** and **drag & drop of rows**
(with auto-scroll at the top and bottom edge) work at every depth too. Open cells, expanded
rows, dragged widths and table/flip choices at every depth survive edits.

### Open whole rows and columns

Click a **row number** to select the whole row, click a
**column header** (its name, not the arrow) to select the whole column; **Shift+click**
extends to more rows or columns. Then press **+** to open the nested cells of the selection
one level, and again for the next level inside them; **−** closes the deepest open level
first, then the cells. The same entries are in the **Table** submenu (**Expand / Collapse
Selected Cells**). Without a table selection, **+** / **−** open and close the selected
grid rows one level. Open cells stay open after edits.

### Table or rows

The small table glyph after the group's name (or the context menu's
**Display as Table**) switches the group between the table and the standard display,
where every member is its own row numbered `<1>`, `<2>`, … The choice is kept per group
while the document is open.

### Flip Rows/Columns

The corner cell of a table (or the context menu entry) transposes
it: the columns become rows and the numbered members become columns - handy for wide
tables with few rows. Sorting, editing and the inline sub-trees keep working.

### Whole rows and columns

Right-click inside a table for the **Table** submenu: **Insert
Row Before / After** and **Append Row** add a member with every column present but empty;
**Insert Column Before / After…** adds an attribute (type `@name`) or a child element
(`name`) to every member; **Rename Column…** (also: double-click a column header) renames
it in every member. Each of these is one undo step. Typing or pasting into an empty cell
whose member lacks that child element creates the element where the schema declares it
(FundsXML: `TotalPercentage` right after `TotalValue`), not at the end of the member; without
a schema the order of the columns decides. **Add Child Element**, **Paste as Child** and the
Properties pane's **VALID CHILDREN** place new elements the same way. **Drag a column header** onto another
header to move that column - a blue line shows where it lands; the child element (or
attribute) moves in every member, one undo step. Attributes move only among attributes.

### Sticky table headers

While you scroll through a long table, its header row (the column
names, or the record numbers in a flipped table) stays at the top below the scroll header and
slides away with the table's last row. A table inside an opened cell keeps its header too,
just below the header of the table around it. It works like the real header: click a name to select
the column, the arrow to sort, drag to move or resize a column.

### Spreadsheet exchange

Click a table cell to select it, **Shift+click** another cell
(or a row number) to select a range, **Ctrl+A** selects the whole table. **Ctrl+C** copies
the selection as tab-separated text (the whole table with a header line); the context menu
offers **Copy Table as Tab-separated Text**. Values arrive in the spreadsheet unchanged and
each in its own cell, even when they contain tabs, line breaks or quotes (the clipboard holds
quoted text plus an HTML table; values such as `00123` stay text). Copy a range in Excel or LibreOffice, select a
table cell and press **Ctrl+V**: the values fill the table from that cell to the right and
down, overwriting existing cells; extra rows become new elements. One undo step.

### Key figures of selected cells

Select two or more table cells and the **status bar** shows their key figures, as a
spreadsheet does:

- **Numbers** (`preis`, `wert`): count, sum, average, minimum and maximum, e.g.
  `Count 8 · Sum 1,961.75 · Avg 245.22 · Min 44.50 · Max 899.00`.
- **Dates** (`xs:date`, `xs:dateTime`, `xs:gYearMonth`): the earliest and the latest value and
  the span between them, e.g. `2026-01-12 – 2026-06-02 (141 days)`. Times with a time zone
  are compared as points in time.
- **Text**: the count and the number of distinct values.

Values are read in XML notation (`1234.50`, not `1.234,50`), and the sums are exact: no
binary rounding, `0.1 + 0.2` gives `0.3`. The kind follows the majority of the selected
values; values of another kind are counted as **not numeric** or **not a date** and left
out, like text in a spreadsheet sum. Empty cells are counted separately.

**Selecting cells as in Excel:**

- **Click** a column header to select the whole column, **Shift+click** a cell to extend
  the range.
- **Ctrl+click** (Cmd+click on macOS) adds a single cell, or removes it again when it is
  already selected. **Ctrl+click on a column header** adds the whole column, and
  **Ctrl+Shift+click** extends the range you added last.
- A click without Ctrl starts a new selection.

With several ranges selected, **Ctrl+C** copies their values as one column, a value per
line, and **Delete** removes the nodes of every selected cell in one undo step.

![A column of prices selected: the key figures in the status bar](../../img/unified-shell-grid-statistics.png)

**Click the figures in the status bar** for every figure at once: one row for all selected
cells and one row per column, including the median. From there:

- **Copy Figures** copies the table; paste it into Excel or LibreOffice and the figures
  arrive as numbers (unrounded, with a decimal point).
- **Copy Values** copies the selected values, one column per table column.
- **Export** writes the figures and the values to an **Excel workbook** (`.xlsx`, numbers
  as number cells) or a **CSV file**.

![The figures popup: total and one row per column, with copy and export](../../img/unified-shell-grid-statistics-popup.png)

Large selections (from 20,000 cells) are computed in the background; the status bar says
so until the figures are ready. The JSON grid shows the same figures for its tables.

### Delete in a table

**Delete in a table** removes exactly what is selected: on one or more **cells** only their
nodes go - the element (all children of that name) or the attribute is removed completely,
no empty `<TotalPercentage/>` is left behind, and the row stays. Rows selected on their
**row numbers** (click, Shift+click for a range) are deleted as whole rows. Empty cells
delete nothing; one **Undo** restores everything. **Delete** in a cell's context menu works
the same way for the clicked cell.

## Selecting and navigating

### Keyboard navigation

**Keyboard navigation** works as soon as the view opens (no click needed):
**↑/↓** walk the rows, **→** expands a collapsed element, **←** collapses it (or jumps to
the parent), **Space** or **Enter** toggles a container (on a leaf row Enter starts renaming it),
**Home/End** jump to the first/last row, **F2** renames, and the usual **Ctrl+C/X/V**,
**Ctrl+D** (duplicate) and **Delete** act on the selected node. On an **attribute row**
Delete (and **Delete** in its context menu) removes only that attribute - the element stays -
and selects the next attribute, else the element; several selected attribute rows go in one
undo step.

### Several rows at once

**Ctrl+click** adds or removes a row from the selection,
**Shift+click** selects every sibling between the selected row and the clicked one.
**Shift+click on the arrow** of a selected row expands or collapses all selected rows.

### Expand Fully

**Expand Fully** (**Ctrl+Shift++**) opens the selected container with everything below it;
**Collapse Unselected** (**Ctrl+Shift+−**) folds every container except the path to the
selection. Both, plus **Expand All / Collapse All**, are in the context menu. The expanded
state and the selection survive edits, undo and sorting (rows are tracked by their XPath).

### Search

**Search** (Ctrl+F) finds names and values in the rows and in the cells of embedded tables,
including the content of cells that are still closed (nested elements, attributes such as
`ccy="EUR"`) at any depth; a hit opens the cells and expands what hides it, then selects it.
Enter / Shift+Enter walk through all hits.

### Copy XPath / Copy Node

the grid's context menu offers **Copy XPath** (**Ctrl+Alt+X**),
**Copy Cell Content** (**Ctrl+Shift+C**) and **Copy Node (XML)** (**Ctrl+Alt+C**); all three
shortcuts also work directly on the selected node. **Ctrl+Shift+X** toggles the Query
Console everywhere, including while the grid has focus.

For a repeating group shown as a table (for example three `<Amount>` elements under
`<TotalValue>`), **Copy Node (XML)** on the group's name cell or on the table header copies
**every** member, one per line; on a table row or cell it copies only that element. The
**Copy Node (XML)** button in the [Properties panel](properties.md) does the same.

### Go to Definition

right-click an element → **Go to Definition** opens the bound XSD in the
Graphic view, expanded along the element's path, with the card of its declaration selected - see
[Go to Definition](index.md#go-to-definition). The entry is disabled while no schema is bound.

## Editing

### Editing every node kind

Double-click a value to edit it - with a bound schema the editor
follows the declared type: a **dropdown** for enumerations (elements and attributes, in tree rows,
table columns and opened cells, also unions of enumerated types), date pickers, number spinners and checked text
fields - also comments, CDATA sections and processing instructions (see
[Typed values](#typed-values) below); double-click the name of an attribute or a processing
instruction to rename it. **Enter** or a click anywhere else keeps the new value, **Esc**
discards it. A context menu closes as soon as you click somewhere else. **Click the type icon** of a row (or press **Ctrl+Alt+T**) to
change the node's type - element, attribute, text, CDATA, comment or processing instruction;
name and value are kept, attributes move into their element's attribute list. Containers
with child elements keep their type. **Wrap in Element…** (**Ctrl+Alt+W**, context menu)
puts a new parent element around the selected node. **Edit as Raw Text…** (**Ctrl+Alt+R**)
opens the selected element's content as markup (entities unresolved) and parses it back;
not well-formed markup is reported and the editor reopens. All of these are undoable.

### Drag & drop

Drag a node by its name cell: drop it on the upper or lower third of another
name cell to place it before / after that node, on the middle (or anywhere in an expanded
element's cell) to append it as a child. A blue line or frame shows the target; hold **Ctrl**
to copy instead of move. Text dragged in from other applications replaces a value when dropped
on a value cell; dropped on a name cell, an XML fragment becomes new nodes and plain text a
text node. A node is never dropped into its own subtree; every drop is one undo step.

### Entry helpers

With an XSD bound, the **Properties** pane beside the editor lists for the selected grid row what
the schema allows there - in the grid as in the Text and Tree views:

- **SIBLINGS** - the elements allowed next to the selected one. A click inserts after it,
  right-click for *Insert Before the Selection* or *Append to the Parent*.
- **VALID CHILDREN** - the elements allowed inside it; a click adds one at its schema position.
- **EXAMPLE VALUES** - `xs:example` values or the enumeration; a click sets the value.
- **DECLARED, NOT SET** - the attributes it may still get.

Required entries carry a `*`, entries that cannot occur again there are greyed out. Every
insertion is one undo step. See [Properties](properties.md).

### Typed values {#typed-values}

With a bound XSD the inline editor follows the type behind an element or attribute, however it is declared: a
named type derived in several steps (FundsXML's `PercentageType` → `xs:decimal`), simple content of a complex type
(an amount with a currency attribute), a list or a union.

| Type | Editor |
|------|--------|
| Enumerations, unions of enumerations | Dropdown (you can still type another value) |
| `boolean` | Toggle |
| `date`, `dateTime`, `dateTimeStamp`, `time` | Date picker / hour-minute-second spinners. A timezone (`Z`, `+01:00`, `-05:00`) and fractional seconds are kept and shown next to the spinners; a value you do not change is written back exactly as it was |
| `integer` and its derivations, `decimal`, `float`, `double` | Number spinner. The value is written as XSD expects it (`3.5`), whatever your language: a comma you type is taken as the decimal separator. Nothing is rounded or replaced by 0; an empty value stays empty. The arrows step by 1 or by the smallest fraction `fractionDigits` allows and stop at the bounds. `float`/`double` also take exponents (`1.5E3`), `INF`, `-INF` and `NaN` |
| `duration`, `gYear`, `gYearMonth`, `gMonth`, `gMonthDay`, `gDay`, `hexBinary`, `base64Binary`, `QName` | Text field showing an example of the form (`P1Y2M3DT4H5M6S`, `--12-24`, …) while empty |
| Strings, tokens, names, lists, other types | Text field |

Every editor checks the value against the complete type while you type, with the same engine as the validation:
the built-in type's form and range (`unsignedByte` 0–255, `positiveInteger` ≥ 1, valid dates), and every facet of
every derivation step - patterns (XSD regular expressions, all steps must match), length limits after whitespace
normalisation, inclusive and exclusive bounds, `totalDigits`, `fractionDigits`, `explicitTimezone`. A value that
does not fit gets a red outline and the reason as tooltip.

Such a value is **not blocked**: it is written, and a notification names the field and the reason - also for a table
cell and for a pasted block of cells (one notification with the number of values). The Problems panel lists it
after the next validation (**F8**).

## Filters and formulas

### Filters

Right-click an element → **Filter…** and enter an XQuery 3.1 expression evaluated
with that element as context, e.g. `Month[number(Min) > 10]`: below the element only the
matching nodes (with their ancestors and subtrees) stay visible, repeating groups shrink to
their matching members. A blue funnel line under the element shows the expression - click
the funnel to switch the filter off and on, double-click the line to edit it. To remove a
filter, right-click its funnel line (or the element / the table cell it was set on) →
**Remove Filter**; **Remove All Filters** clears every filter of the view. **Filter to Focus** filters the root down to the selected node - on a row
of an embedded table, the table keeps only that row. Right-clicked inside a table, **Filter…**
filters the element that holds the table (on a group row too). Started on a simple value - a table cell such as `Country` = `AT` in a `Position` row, or a leaf row / attribute outside a table - the dialog opens with a matching expression already filled in and selected, e.g. `Position[Country='AT']` (`Position[@id='p1']` for an attribute), set on the element holding the `Position`s; press Enter to apply it or type to replace it. An existing filter is shown instead. On a cell with nested content
(e.g. `22 × <Datenpunkt>`) it filters that cell's content only: the cell opens and the filter
goes to its record, every other node stays complete. Inside an opened cell the target is
the cell's record: in the `Datenpunkt` table of a `PK.006…` row, **Filter…** with
`Datenpunkt[starts-with(Wert_C0010PK, 'AT')]` leaves only those Datenpunkte in that cell; the
funnel line is the cell's first row and the record's formulas still sum all of its data. A
filter higher up reduces the opened cells below it as well, e.g. on the root
`*/Datenpunkt[starts-with(Wert_C0010PK, 'AT')]` for every record at once. Filters
only change the display; an invalid expression is reported and filters nothing. A filter
lives while the document is open unless you save it: right-click it → **Save Filter in
Document** stores it in the file as `<?fxt-filter expression="…"?>` in the filtered element
(one undoable edit; its funnel line then starts with `saved ·`). A saved filter always comes back
**switched off** when the file is opened, so nobody sees a filtered grid without knowing it:
the grey funnel line shows it, and a click on the funnel or right-click → **Filter Active**
switches it on. Editing a saved filter updates the file; **Remove Filter** / **Remove All
Filters** also remove it from the file, unticking **Save Filter in Document** only from the
file. A filter on an element with more than 20,000 nodes below it is evaluated in the
background: its funnel line ends with *(evaluating…)* and the grid stays usable. Until the
result is in, the grid keeps the filter's previous result (after an edit) or shows all rows
(when it is new), then filters once the result arrives.

![A saved filter after opening the file: the grey "saved ·" funnel line, the table complete](../../img/unified-shell-grid-saved-filter.png)

![The same filter switched on: only the AT positions remain in that cell, the sums still cover all](../../img/unified-shell-grid-cell-filter.png)

### Filter row (filters per column)

For the everyday case - one condition on one column - every table has an optional
**filter row** under its column headers. Select a cell and press **Ctrl+Shift+L**, or
right-click the table → **Filter Row**: the row appears and the filter cell of the selected
column opens. Type a condition; the table narrows while you type. **Enter** (or clicking
elsewhere) keeps it, **Esc** puts back what the cell held before. Click any other filter cell
to filter by that column too - a row stays only when it matches **all** column filters.

| You type | A row stays when the cell … |
|----------|-----------------------------|
| `abc` | contains `abc` (upper/lower case ignored) |
| `*abc*`, `abc*`, `a?c` | matches the pattern as a whole (`*` any text, `?` one character) |
| `=abc` / `<>abc` | is `abc` / is not `abc` (patterns allowed: `<>*test*`) |
| `> 10`, `>= 10`, `< 10`, `<= 10` | is a number above / below 10 - with a date (`>= 01.03.2026`, `< 2026-03-01`) a date after / before it |
| `10..20` | lies between both values, both included (numbers or dates) |
| `=` / `<>` | is empty / is not empty |
| `EUR | CHF` | matches either condition |
| `/^(AT|DE)/` | matches the regular expression |
| `!…` | does **not** match the condition after `!` (`!*test*`) |

Numbers may use grouping and a decimal comma (`1,234.50`, `1.234,50`); dates are read as
`2026-03-14`, `14.03.2026`, `03/14/2026` or `2026-03`. A comparison with a number or a date
skips cells that are neither. A condition that cannot be read (`/[/`, `>` without a value) is
outlined in red, tells why in its tooltip and filters nothing.

The funnel in the filter row's first cell turns blue and counts the rows shown while a column
filter hides rows; click it to clear all column filters of the table (or right-click →
**Clear Column Filters**). A filtered column also shows a small funnel in its header, so you
see it with the filter row hidden too (Ctrl+Shift+L again, or untick **Filter Row**; the filters
keep working). Column filters belong to the view: they survive edits, sorting and switching
views and are dropped when the document is closed. They work in flipped tables (the filter
cells are then a column beside the headers), in tables inside opened cells, together with a
**Filter…** expression on the element above (that one applies first) and in the
[JSON grid](../json-grid.md). Sorting a filtered table sorts all its rows, also the hidden ones.

![The filter row of an orders table: customer a*, amount > 300, date being typed - 3 of 12 rows remain](../../img/unified-shell-grid-column-filter.png)

### Formulas

Right-click an element → **Add Formula…**: a name and an XQuery 3.1 expression
evaluated with that element as context (e.g. `avg(Month/Min)`). The formula row (icon `ƒ`)
shows the expression and, below it, the live result - or the error in red; double-click the
expression or the name to edit it. Formula rows are listed first under their element, above
its tables and other children (in the file they stay where they are). A new formula is
selected and its element expanded.
Right-clicked inside a table, the formula goes to the element that holds the table (e.g.
`avg(Month/Min)` on the parent of the `Month` rows), since a table cell cannot show it. When
that element is itself a row of an outer table, its formulas are listed first in its opened
cell — in the cell of the group the expression names (`sum(Datenpunkt/Wert)` → the
`Datenpunkt` cell), otherwise in its first cell. An element can hold several named formulas,
e.g. one sum per numeric column; `format-number(sum(Datenpunkt/Wert ! xs:decimal(.)), '#,##0.00')`
gives an exact sum with two decimals and thousands separators (`12,005,649.85`). The German
number format is predeclared as `de`: `format-number(…, '#.##0,00', 'de')` gives
`12.005.649,85`. Formulas are saved in the file as
`<?fxt-formula name="…" expression="…"?>` instructions. Formulas and filters see only their own
element and what is inside it — not the rest of the document, nor other files (`doc()`,
`collection()`, `unparsed-text()`): `//Position` in a formula on
`AssetMasterData` finds nothing. Put the formula on a common ancestor instead (e.g. the root). A formula over more than 20,000 nodes
is computed in the background: it shows `…` until its result arrives, and is computed again
only after the data changed. **Store Formula Result in Document**
also writes the result into an element named after the formula, right after it;
**Recalculate Stored Formula Results** refreshes all of them in one undo step.

![Named sums of a table record (German number format) at the top of its opened cell](../../img/unified-shell-grid-cell-formulas.png)

## Validation markers and large files

### Validation markers

After a validation (Validation panel), rows whose element has a
problem show a red **!** at the end of the name cell and a red value; hover the row for the
message. Problems inside a repeating group mark the member's row number. The markers clear
on the next grid edit and come back with the next validation. Selecting a problem in the
PROBLEMS panel keeps the grid open and reveals it: the row or table cell is selected, opened on
the way and briefly highlighted.

### Sibling groups

**Sibling groups** for very large files (**⋯** menu → *Sibling groups: 100 / 1,000 / 10,000
nodes*, remembered): an element with more children than that shows them in collapsed groups
such as `record <1001..2000>`; opening a group closes the other groups of the same element.

### Large files

**Large files** (from 8 MB of text). Grid edits are not written into the text after every
change: the text follows when you switch to the Text view, save, validate or transform. While
it is written back, a loading indicator shows and the text is read-only for a moment.

When an edit in the grid, the Tree view or the Properties panel is written into the text, the rest of
the document keeps its form: the `<!DOCTYPE …>` declaration stays, and attributes written on lines of
their own stay there.

## Next steps

- [JSON grid](../json-grid.md)
- [Edit the properties of a node](properties.md)
- [Convert formats](../convert.md) - whole documents to Excel or CSV
