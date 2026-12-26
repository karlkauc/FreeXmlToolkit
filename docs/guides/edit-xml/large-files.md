---
description: "Open XML files of several gigabytes in the Large File Viewer: text, structure, statistics, validation, and editing a part of the file."
---

# Large File Viewer

The **Large File Viewer** shows text and XML files of any size: a 1 GB file opens in a few seconds
and needs only a few megabytes of memory. It reads the file from disk as you scroll, instead of
loading it into the editor. Use it for files that are too large for the editor, or when you only
want to look at, search, analyse or change a part of a large file.

<!-- video: large-files -->

## Opening a file in the viewer

- **Opening a large file:** a file of 50 MB or more asks how to open it: **Open in Viewer**,
  **Open in Editor** or **Cancel**. From 150 MB on the question recommends the viewer (in the editor,
  opening and actions such as Fold All take seconds to a minute); from 400 MB, **Open in Editor** asks
  once more (**Open in Editor Anyway**). In the editor, **Format** and **Minify** of a very large
  document are refused with a notice when not enough memory is left for them. A file too large for the editor's memory limit (see
  [Memory and large files](../../reference/settings.md#memory)) offers only the viewer, names the memory
  limit the file would need and offers **Increase Memory…**, which opens the memory setting (it takes
  effect after a restart).
- **File → Open in Large File Viewer…** opens any file in the viewer, whatever its size.
- **A file on one line:** an XML, JSON or YAML file with a line of 50,000 characters or more - a
  minified document - opens in the **Tree** view, because the text editor needs seconds to lay out
  such a line. A bar above it offers **Format** (pretty-prints the document as one undo step, then
  shows the text), **Show as Text** (the text as it is, slow) and **Close**. The same happens when
  you paste such a line into the text view: the document switches to the Tree view before the line is
  laid out, and the bar offers to format it. Typing in a long line you chose to show as text does not
  switch back. A line longer than **2 MB** is never shown as text - drawing it made the window hang
  for minutes: the bar offers **Format** and **Open in Large File Viewer** (for a saved file without
  unsaved changes; the editor tab closes) instead of **Show as Text**, and switching to the Text view
  shows the bar again. Start the application with `-Dfxt.longLineTree=false` to open such files in the
  text view as before.
- **The Tree view of a large document** (20,000 shown nodes or more) opens with the root and its
  children expanded; deeper levels are built when you expand them, so the view opens at once even
  for a file of a hundred megabytes. What you expanded stays expanded after an edit, and selecting a
  node elsewhere (Go to Definition, a problem, the Text view) opens the way to it.

The tab is named `<file> (viewer)`. While the file is read for the first time, a progress bar
shows how far it is (a 1 GB file takes a few seconds on an SSD); **Cancel** stops it. The bar above
the text shows the size, the number of lines and the encoding.

**Reading starts at once:** while a large file is indexed for the first time, its start is shown
after a moment and grows as the index does (the info line says *… lines so far · indexing 37 %*). You
can scroll, select, copy and go to a line in the part already indexed; the place you chose stays when
indexing ends. Search, validation and the XML tabs are available once the whole file is indexed.

**Opening the same file again is instant:** for a file of 64 MB or more, the viewer keeps its index in
the application's cache folder (`~/.freeXmlToolkit/cache/largefile`). It is used only while the file
is unchanged (same size, time and first and last 64 KB); the status line then says *Index read from the
cache*. The size of the cache is set under **Settings → Appearance → Memory → Large File Viewer: index
cache (GB)** (default 2 GB, 0 turns it off; the entries used longest ago are removed first); **Clear**
next to it deletes it.

The viewer has five tabs: **Text**, **Problems**, **Structure**, **Graphic** and **Statistics**. The
last three are available for XML files.

## Text

| Action | How |
|---|---|
| Scroll | Mouse wheel, Page Up / Page Down, Home / End (first / last line of the file) |
| Move anywhere in the file | Click or drag in the scroll bar on the right; it stands for the whole file, its tooltip names the line and how far into the file it is |
| Go to a line | Type the number into **Line** (or press **Ctrl+G**) and press Enter |
| Select | Click a row; Shift+click or Shift+arrow keys extend the selection |
| Copy | **Ctrl+C** copies the selected rows (up to 100,000) |
| Find | Type into **Find** (or press **Ctrl+F**) and press Enter; **Regex** and **Match case** refine the search |
| Next / previous match | **F3** / **Shift+F3**, or click a match in the list below the text |
| Show in Structure | Right-click a row or a match → **Show in Structure** |
| Bookmark | **Ctrl+F2** (or right-click → **Toggle Bookmark**) sets or removes one on the selected line; **F2** / **Shift+F2** go to the next / previous; **Ctrl+Shift+1…9** gives it a number, **Ctrl+1…9** jumps to it from anywhere |
| Back / forward | **Alt+←** returns to where you were before a jump (Go to line, a match, a bookmark, Show in Text / Structure, Go to XPath, Go to child #, a switch between Text and Structure) - a row in the Text tab or an element in the Structure tab, shown in its tab; **Alt+→** goes forward again |

The search runs in the background over the whole file, reading several parts of it at the same time,
and lists up to 10,000 matches with their line numbers as they are found - the first one is shown
while the search goes on; clicking one shows its line. Past the last listed match, **F3** goes on
searching the file for the next one, however far away; without a search, **F3** / **Shift+F3** find
the next / previous match from the selected row. Right-click a match → **Count All Matches** counts
every match in the file (the list keeps its first ones). In the Structure tab, right-click an element →
**Find in This Element** limits the search to its bytes (the ✕ next to **Find** searches the whole
file again). The target button next to the find field (◎) limits matches to a part of the XML:
**Names** (element and attribute names), **Attribute values** or **Text** (element text, CDATA
included) - searching `open` in attribute values finds `status="open"` but not `<open>`. Each line is
judged on its own, which fits files with one tag per line; in a value or comment that spans lines the
judgement can be wrong. **Settings → Appearance → Memory → Large File Viewer: parts read at once (search, filter, statistics)** sets how
many parts are read at once (0 = automatic, up to 4; 1 for hard disks and network drives). **Show in Structure** opens the Structure tab at the
element that contains the row (or the match), with the tree expanded down to it. The status bar
shows the line and the byte offset of the selection.

The scroll bar marks search hits (blue), validation problems (red) and bookmarks (yellow), so you see where in the file
they are. A file of any number of lines can be scrolled to its end: the list holds ten million rows at
a time and moves on as you scroll (130 GB can have billions of lines).

XML is coloured line by line (tags, attributes, values, comments). A line longer than 4 KB, such as a
minified document on one line, is shown as several rows; the continuation rows are marked with `↪`
instead of a line number. A match that spans two such rows is not found.

## Structure (XML)

![Large File Viewer, Structure tab: tree on the left, records as a table on the right](../../img/large-file-structure.png)
*The children of the selected element as a table, loaded a page at a time*

The **Structure** tab shows the elements without reading the whole file:

- **Tree** (left): the root element; expanding an element lists its children, 1,000 at a time.
  **Load more…** at the end of a list reads the next 1,000, **Previous page…** at its start the
  1,000 before. Each element shows its name, its first attribute and, for an element with only
  text, the text.
- **Table** (right): the children of the selected element as records, one row per child. The columns
  are the children's attributes (`@id`, …) and the texts of their simple child elements (elements
  that contain only text, such as `<amount>`), so a file of records reads like a spreadsheet. The
  first column is the child's number. **Load More** adds the next 1,000 children.

Jump to any element:

| Action | How |
|---|---|
| Go to an element by its path | Type it into **Go to** (or press **Ctrl+L**) and press Enter: `/orders/order[42]`, `order[42]/item[2]`, `*[3]` (the third child, whatever its name). A step without a position means the first. A path without a leading `/` may start below the root element; `//` is not supported. |
| Go to child number *n* | Type the number into **Child #** above the table and press Enter |

The tree is expanded down to the element and the page of 1,000 children that contains it is shown,
so even child 1,500,000 of the root is reached in seconds. To jump to a child number, the children
of the element are counted once (a few seconds for a 1 GB file); after that the table shows "of
*n*" with the total.

Right-click an element in the tree or a row in the table:

- **Show in Text** (or double-click a row): the element in the **Text** tab.
- **Show in Graphic** (or Alt+double-click a row): the element in the **Graphic** tab, where it can be
  edited (see below).
- **Open as New Document**: the element (up to 50 MB) as a new, unsaved document in the editor.
- **Copy XPath**: the element's path, such as `/orders[1]/order[42]`.

**Export ▾** above the table writes *all* children of the selected element — not only the loaded
1,000 — to a **CSV** file (UTF-8, Excel-compatible) or an **Excel** workbook (a summary sheet and the
records; a new sheet every 1,048,575 rows). The columns are the same as in the table; values are not
cut. The export reads the file twice (first the columns, then the rows), so memory stays flat: two
million records take about half a minute.

**Filter** above the table shows only the children of the selected element that match — out of all
of them, not only the loaded 1,000. Two ways to say which:

- **Conditions** on the table's columns (an attribute such as `@status`, a child element's text such
  as `amount`, `Element` for the name, `Text` for the element's own text): `=`, `≠`, *contains*,
  *starts with*, *matches regex*, `<`, `>`, `≤`, `≥`, *is empty*, *is not empty*; **All conditions
  (AND)** or **Any condition (OR)**, **Match case** for text. Numbers compare by value (`1.0` = `1`,
  `9` < `10`); dates in ISO form (`2026-01-31`) compare correctly as text.
- **XPath**: an XPath 3.1 expression evaluated on each child, which matches when it is true, for
  example `@status = 'open' and sum(item/@price) > 100`. The namespace prefixes declared in the file
  above the element can be used; unprefixed names mean the default namespace there.

**Apply Filter** reads the element's children once from start to end - once the structure index is
built, in several parts at the same time (as many as the search, see *Settings → Large File Viewer:
parts read at once (search, filter, statistics)*); matches appear in the table as
they are found and the line above it counts them ("5,555 of 50,000 children of /orders[1] match"); the
first 10,000 are listed. Double-click a match to see it in the Text tab, Alt+double-click (or
**Show in Graphic**) to open the grid at that child. **Matches ▾** exports the matches as **CSV** or
**Excel** (all of them, like Export) or **extracts them as XML**: a new file with the same root and
ancestors (start tags as in the file) and every matching child byte for byte. **Clear** lists the
children again.

**Structure index:** for an XML file of 128 MB or more, the viewer reads the file once more in the
background after opening it and notes every 64 MB which elements are open there; the info line shows
*structure index 37 %* and then *structure index ready*. From then on **Show in Structure**, **Go to**,
**Child #** and **Previous page…** read at most 64 MB instead of everything before the element, and
the table shows the number of children of a large element ("of *n*") without counting them. The
index is kept in the cache like the row index, so it is made only once per file version; you can work
in the viewer while it is made. Indexes cached by a version before 3.10.0 are made once more.

The structure is read from the bytes of the file on demand, so the first 1,000 children of the root
of a 1 GB file appear in well under a second. Reading assumes a well-formed document; DTD
declarations are skipped; the predefined entities and character references (`&#233;`) are decoded,
other entities are not expanded.

## Graphic: view and edit a part of the file (XML)

The **Graphic** tab shows a part of the file — a *window* — in the same grid as the editor's
[Graphic view](grid.md): repeating elements as tables, nested elements, sorting, filters and
inline editing. A window is at most 20 MB:

- an element that fits is shown as a whole (inside its parent);
- for a larger element, such as a root with millions of records, the window holds a page of up to
  1,000 of its children. Choosing **Show in Graphic** on a row of the table starts the window at
  that row. **◀** / **▶** move to the previous / next children.
- when a page would start with a child that is itself larger than 20 MB, the window opens that child
  instead and shows a page of its children.

Opening the tab without choosing an element shows the whole document when it fits, else the first
1,000 children of the root.

### Editing

Change values, attributes and elements in the grid as in the editor; **Undo** / **Redo**
(**Ctrl+Z** / **Ctrl+Y**) work within the window. The header shows **● edited** while the window
has changes that are not written yet.

- **Apply to File** (**Ctrl+S**) writes the window into the file. Only the window's bytes are
  replaced; everything before and after it stays byte for byte as it was, and so does every element
  in the window you did not change. Afterwards the same window is shown again. How it is written:
  - **In place** (status: *written in place, without copying the file*), when the changed content is
    not longer than before and the window's parent holds only elements (no text next to them, no
    `xml:space="preserve"`): only the changed bytes are written into the file itself, the rest of the
    window's length is filled with spaces between the elements. This takes a moment even for a file of
    130 GB and needs no free space. The bytes being replaced are first saved in a journal; if the
    program or computer stops in the middle, the next opening of the file says so and offers
    **Restore** (the content from before the change) or **Keep as Is**.
  - **As a copy** otherwise (the content got longer, or a backup is kept): the file is written to a
    temporary file next to it, which then replaces the original, so the original is untouched if
    writing fails or is cancelled. A 1 GB file takes about 10–20 seconds on an SSD.

  Either way the index is not built again: only the rows around the change are read, the rest is
  moved by the difference; the structure index follows too as long as the window keeps the same
  elements (else it is made again in the background).
- **Discard** drops the changes and reads the window again from the file.

Moving to another window, reloading or closing the tab with changes that are not written asks
first: **Apply to File**, **Discard** or **Cancel**. Quitting the application offers to discard
them.

Notes on writing:

- An element you changed is written as the grid formats it (attribute quotes), on one line where it
  was; unchanged elements and the rest of the file keep their formatting. If you added or removed
  elements, the window's whole content is written as the grid formats it.
- The attributes of the window's parent element (the grid's top row) cannot be changed from a window
  of its children; only the children are written.
- Characters the file's encoding cannot represent (for example € in an ISO-8859-1 file) are written as
  character references (`&#x20AC;`).
- If another program changed the file since the window was read, **Apply to File** refuses; reload
  the file first.
- With **Settings → Appearance → Memory → Large File Viewer: keep a backup (.bak) when writing**, the
  previous version is kept as `<name>.bak` next to the file (the next write replaces it); the status
  line names it.

## Statistics (XML)

![Large File Viewer, Statistics tab with counts per element](../../img/large-file-statistics.png)
*Counts, occurrences per parent, attributes and a sample value for every element*

**Scan** reads the whole file once and lists every element path (names from the root, without
positions, such as `/orders/order/item`). For a file of 64 MB or more the result is kept in the index
cache: scanning the same, unchanged file again shows it at once (the summary says *From the cache*);
any change to the file makes it read again.

| Column | Shows |
|---|---|
| **Element** | The element, indented by its depth (the full path in the tooltip) |
| **Count** | How many elements have this path |
| **Per Parent** | How often it occurs in one parent element: one number, or the range (`0–3` means some parents have none) |
| **Type** | What the texts look like (with **Value profile**): integer, decimal, boolean, date, date-time, time or text |
| **Distinct** | How many different texts there are (`≈` when estimated: above 100 different values the count is an estimate, about 2 % off) |
| **Attributes** | The attribute names seen |
| **Text** | Whether the element has text of its own |
| **Sample** | The first text found |

The summary line counts elements, attributes, the depth and the paths. Double-click a path to show
its first element in the Structure tab. A 1 GB file takes about 10 seconds (about twice as long with
**Value profile**); at most 10,000 different paths are listed.

**Value profile** (on by default) also looks at every text and attribute value. Select a path to see,
below the table, for its text or each of its attributes (**Values of**): how many values there are and
how many are empty, their lengths, the share of each type, the smallest and largest value (numbers by
value) and the most frequent values with their share. The memory needed stays small however large the
file is.

Double-click a frequent value (or right-click → **Filter Records by This Value**) to see the records
that have it: the Structure tab opens at the first element holding such records and filters its
children - for an element's text by that element (`status = open` for `/orders/order/status`), for an
attribute by the attribute (`@status = open`).

**Generate XSD** writes an XML Schema that describes the file from the statistics and opens it as a
new document: one element declaration per path with its type inline; children whose order never varies
become a sequence with minOccurs / maxOccurs from the occurrences per parent (otherwise a repeating
choice); text and attribute types from the value profile (text when some values are empty); up to 20
different values of a text that recur become an enumeration; an attribute present on every element is
required; elements and attributes of other namespaces are allowed by `xs:any` / `xs:anyAttribute`.
The schema validates the file it was made from — check its types and occurrences against the data
you expect before using it for other files.

## Validation

**Validate** in the toolbar checks the whole file while reading it as a stream, so memory stays
flat whatever its size (a 1 GB file: well-formedness in about 10 seconds, XML Schema validation in
about 25 seconds, with less than 20 MB of memory):

| Item | Checks |
|---|---|
| **Against the Declared Schema** | The schema the document names (`xsi:schemaLocation` / `xsi:noNamespaceSchemaLocation`, resolved as in the editor, also through the [Schema Library](../design-schemas/schema-library.md)); the menu shows its file name, or "(none)" |
| **Against a Schema…** | An XML Schema (`.xsd`, 1.0 or 1.1) you choose |
| **Well-Formedness Only** | That the document is well-formed XML |

The **Problems** tab lists severity, line, column and message; double-click a problem to see its
line in the **Text** tab. The check stops after 1,000 problems, and at the first error that makes
the document not well-formed. A progress bar shows how far it is; **Cancel** stops it. Schematron
is not available for large files.

`fxt-cli validate` validates XML files of 64 MB or more the same way (without Schematron), see
[Command Line](../../automate/cli-validate.md#validate).

## Changes on disk

When another program changes or deletes the file while it is open, a bar above the tabs says so;
**Reload** indexes the file again (and asks first if the Graphic tab has changes that are not
written). The viewer's own **Apply to File** is no change from outside.

## Limits

- Edits are made window by window (at most 20 MB each). To change the whole file at once, open it in
  the editor if it fits the memory limit.
- UTF-8, ASCII and single-byte encodings such as ISO-8859-1 are supported; UTF-16 and UTF-32 files
  are not.
- Writing as a copy needs free space for a second copy of the file in its folder (a third one with the
  `.bak` backup); writing in place needs none.
- A document that goes beyond a limit of the XML reader - an element with very many attributes or very deep
  nesting - cannot be shown in the editor's Tree and Graphic views; they say so and name the limit. The Text view
  and the Large File Viewer show such a file.

## Next steps

- [Validate folders and export results](../validate/folders.md)
- [fxt-cli: validate and query](../../automate/cli-validate.md) - streaming validation of very large files
