---
description: "Release notes of FreeXmlToolkit 3.x: what is new in every 3.x version, the current release first."
---

# What's new: 3.x

Release highlights of the 3.x versions, the current release first. What the next release brings is on
[What's new](whats-new.md).

## 3.13.0 (2026-12-26)

### Good to know before you update

- **`fxt-cli validate` no longer passes a file whose schema is missing.** When the schema an XML file names cannot be
  loaded, the file is reported as *not validated* with the reason, and the exit code is 3. A build that passed
  because of this fails now; `--no-schema-lookup` checks well-formedness only.
  [More](../automate/cli-validate.md)
- **The MCP tool `validate` does the same:** it answers *not run* instead of *valid*.
  [More](../automate/mcp-server.md)
- **`${xmlunit.isDateTime}` is stricter** in XML comparisons and scenario checks: the whole text has to be a date, and
  the date has to exist. `2020-02-30` or a date followed by other text is a difference now.
  [More](../guides/compare-merge.md)
- **XProc pipelines: two changes in XML Calabash 3.1.4.** The extension steps for RDF and SPARQL (`cx:sparql`,
  `cx:rdfa`, `cx:rdf-graph`, `cx:rdf-merge`) no longer exist, and `p:directory-list` skips folders it may not read
  instead of failing. [More](../guides/transform-query/xproc.md#steps-that-are-not-available)
- **Stored passwords and API keys belong to one computer account.** They are protected with a key in
  `~/.freeXmlToolkit/secret.key`; values saved by earlier versions are still read. Without that file they have to be
  entered again. [More](../administer/offline.md)

### Security

- **Stricter defaults for files from others.** Stylesheets, pipelines, schemas, XSL-FO documents, previews and
  downloads reach less of your computer and network on their own. [More](../administer/threat-model.md)
- **The trust check of a signature** always looks at the certificate that verified the signature.
- **Certificates you create** no longer come with their passwords in `summary.txt`.

### Signatures

- **Signatures with a bare key verify.** The key may be given as RSA or EC `KeyValue` instead of a certificate.
  [More](../guides/sign-encrypt/signatures.md)
- **Weak methods are named.** Every signature that uses SHA-1, MD5, DSA or a short RSA key is refused with the name of
  the algorithm instead of an application error.

### PDF with XSL-FO

- **Images are found next to your files.** Relative image paths are looked up next to the FO file, the XML input and
  the stylesheet. [More](../guides/publish-pdf.md)
- **Files in other encodings** such as ISO-8859-1 render, and an FO document with an external DTD no longer fails. An
  entity that is only declared in such a DTD is reported.

### Command line

- **`fxt-cli scenario --check --report FILE`** writes the report in the text format, too.
- **`fxt-cli` reads and writes files in the encoding they declare.** ISO-8859-1 files with umlauts no longer stop with
  *Input length = 1*. [More](../automate/command-line.md)

### Smaller improvements

- **Fewer pauses on slow disks:** the first validation, the first keystrokes and the first dialog after a start no
  longer wait for program files to be read; they now come from the startup cache.
- **No pause when the operating system switches between light and dark.**
- **Saving, exporting and opening on slow network drives** no longer freezes the window: comparisons and merges, query
  and transformation results, reports, batch runs and the preview in the browser work in the background.
- **Editing large schemas** (from about 1 MB) in the Tree, Graphic and Overview views no longer pauses after every
  change: the text follows in the background, and saving waits for it.
- **Closed documents free their memory.** Closed tabs stayed in memory with their text, model and views until the
  program ended, and every edit of a schema shown in the Graphic view kept another copy of it.
- **Opening several files with the same schema** at once, such as a folder of XSD or XSLT files, reads the schema only
  once. It is faster and needs much less memory.
- **Large YAML documents:** moving the cursor no longer pauses while the matching node is looked up.
- **No pause in auto-completion** for schemas with long documentation texts.
- **Less than half the memory for large JSON and YAML documents, and for the Tree view of large XML files.**
- **About 40 % less memory for the schema behind auto-completion**, and an idle application returns unused memory to
  the system.
- **About 10 % less memory** for large documents.
- **Updates:** on Linux the application restarts after an update, and on Windows an updated installation uses the
  startup cache from the first start.
- **Save As with selected text** no longer fails when the *edited with* comment is added.
- **A right-click into another table of the XML grid** no longer fails when cells of a longer table were selected.
- **Pasting cells into the XML grid** works when one of the target cells holds nested elements: that cell stays as it
  is, the others are written. Before, nothing was pasted.
- **Large File Viewer:** opening the **Validate** menu no longer pauses while a declared schema is downloaded, and
  **Go to** accepts paths that start below the root, such as `order[42]/item[2]`.
  [More](../guides/edit-xml/large-files.md)
- **Export Problems to Excel after a batch run** holds the problems of every file, with an overview per file.
  [More](../guides/validate/folders.md#exporting-results)
- **Files in other encodings** such as ISO-8859-1 no longer fail when a folder is validated or transformed, as the
  input file of a query, when debugging an XSL-FO stylesheet, decrypting or running XSpec again.
- **The favorites star** of a file row works as soon as you add the first favorite; it stayed greyed out until the panel
  was opened anew.
- **The dialog for converting between XML, JSON and YAML** is fully translated into German.
- **Links open on more Linux desktops,** such as KDE and Wayland.
- **A file opened from the file manager while a dialog is open** no longer blocks the window on Windows.

## 3.12.0 (2026-12-20)

### Split editor and XSLT Workbench

- **Two or three files side by side.** The editor area splits into up to three editor groups, next to each other
  or one above the other, each with its own tabs: Ctrl+\ splits right (Ctrl+Shift+\ down), a tab's menu
  **Editor Groups** moves it to another group, and tabs can be dragged between groups. Every view works in a
  group - text, tree, grid, schema diagram, Settings. [More](../get-started/workspace-tour.md#split-editor)
- **XSLT Workbench.** XML input, stylesheet and the transformation output side by side, with a live preview that
  runs again whenever one of the two documents changes. Open it from the Transform panel, Tools → XSLT Workbench
  or a tab's menu. [More](../guides/transform-query/xslt-workbench.md)
- **Output beside the editor.** View → Editor Layout → Output Beside the Editor shows the transformation output
  as a column of the editor area instead of the bottom panel.

### Filter row in grid tables

- **One filter per column.** Ctrl+Shift+L (or Filter Row in a table's menu) shows an input under the column
  headers of a table in the grid. Plain text finds cells that contain it; `*` and `?` are wildcards, `> 10`,
  `>= 01.01.2026` or `10..20` compare numbers and dates, `a | b` means either, `/regex/` a regular expression and
  `!` negates. Filters of several columns combine, the table's corner shows how many rows are left and clears them
  all. [More](../guides/edit-xml/grid.md#filter-row-filters-per-column)

### Key figures of selected grid cells

- **Sum, average, min and max in the status bar.** Select cells of a table in the grid (Graphic view) of an
  XML or JSON document, e.g. a column of prices, and the status bar shows their count, sum, average, minimum
  and maximum - for dates the earliest and latest date and the span, for text the distinct values. Sums are
  exact, values of another kind are counted apart.
- **Ctrl+click as in Excel.** Ctrl+click adds single cells to the selection or takes them out again,
  Ctrl+click on a column header adds the whole column; Ctrl+C copies the values of all ranges, Delete clears
  them in one undo step.
- **Copy and export the figures.** A click on the figures opens all of them (total and per column, with the
  median): copy them for a spreadsheet, copy the selected values, or export both as Excel workbook or CSV.
  Reports written to Excel now store numbers as number cells.
  [More](../guides/edit-xml/grid.md#key-figures-of-selected-cells)

### Smaller improvements

- **Memory slider warns from 32 GB.** Settings → Memory now says when a limit of 32 GB or more makes the
  start slower and holds no more than 31 GB would. [More](settings.md#memory)
- **Signatures that point at an element by its Id verify.** Signatures from other tools often sign one part of
  the document (`URI="#r1"`); checking them failed with an error unless the part was a `ds:Object`. Now every
  element with an `Id`, `ID` or `id` attribute can be referenced; an Id used twice is never accepted (it could
  hide a forged part), and a reference that cannot be found is reported in plain words.
- **No more pauses in long documents with folding or markers.** The editor's margin built a tooltip for every fold
  arrow, bookmark, lightbulb and breakpoint in advance; in long documents that held the window for up to 10 s. The
  tooltip is now made the first time the mouse rests on a marker. Publishing validation results also no longer
  redraws the margin when the quick-fix lightbulbs stay the same.
- **Schematron: no false XPath errors.** Tests with escaped comparisons (`&lt; 10`) and calls of `current()`,
  `key()` or the schema's own functions were reported as XPath errors; every example schema now checks clean.
- **FinDatEx: XSLT stylesheets are no longer taken for EET files.**
- **The spreadsheet converter opens without a pause for large documents.** It read the whole document while the
  window waited (2.5 s for 133 MB); it now reads it in the background.
- **The startup cache works on Windows and in portable ZIPs.** The Windows packages of 3.11.0 shipped without it,
  and a portable ZIP unpacked outside the UTC time zone skipped it on the first start; both now start with it.

## 3.11.0 (2026-12-18)

- **Faster start, and a picture at once.** The packages bring a startup cache: Java classes come pre-loaded, so the
  window appears in about half the time (Linux: 3.6 s → 1.9 s). On Windows and Linux the start picture is shown
  the moment you double-click, before the program files are read, instead of after several seconds of nothing on a
  computer whose virus scanner checks them. See [FAQ: The application takes long to start](faq.md#the-application-takes-long-to-start).

- **CSV files open as a table.** CSV documents (files, and Excel sheets opened as CSV such as FinDatEx templates)
  open in the Graphic view as a table with a fixed header row; edited cells go back into the text as one undo step,
  and the cells of validation findings are coloured by severity. FinDatEx findings now name their cell's column.
- **FinDatEx: fewer false findings.** XA (supranational) and EU are accepted as issuer country; internal issuer codes
  (type 9) and VAT numbers (type 2) are no longer flagged as "does not fit the column (LEI)"; and a version value
  such as "7.0" or "TPT V7.0" selects the right template instead of the newest one.
- **Raising minOccurs above maxOccurs no longer fails.** In the Properties panel of the XSD editor the other value
  follows: raising minOccurs raises maxOccurs, lowering maxOccurs lowers minOccurs.
- **XSLT errors in Latin-1 modules show their line.** Errors in an included module saved in ISO-8859-1 now come with
  the source line and the marking in the editor.
- **Large File Viewer: records larger than 20 MB open in the Graphic tab.** A page whose first record was larger than
  a window was refused; the window now opens that record and shows a page of its children.
- **Sorting a grid column with several empty cells works again.** Sorting a table column in the Graphic view could
  fail with an error when more than one cell of the column was empty; empty cells now sort together at the end.
- **No pause when switching tabs after grid edits in a large document.** With the Validation panel open, switching
  to a large XML document with unsaved grid edits wrote those edits into the text first (about 3 s for a million
  lines); the schema check now reads the document as it is, and validation writes the edits into the text in the
  background before it runs.
- **Open Folder on the start page asks for the folder.** The card used to switch only to the Explorer; now it
  opens the folder chooser at once and shows the chosen folder in the Explorer.
- **Stylesheets in other encodings transform again.** An XSLT stylesheet or input file saved in ISO-8859-1 or
  windows-1252 (for example with umlauts) failed with an encoding error when it was not open in the editor; the
  Transform panel, the debugger, scenarios, the XSLT preview and the stylesheet generator now read such files like
  the editor does (byte-order mark, XML declaration, single-byte fallback).
- **Smoother scrolling in the XSD Graphic view.** The diagram no longer reads the icons' drawing paths again on every
  repaint, which made large schemas pause for seconds.

## 3.10.0 (2026-12-13)

- **The Large File Viewer for files of 100 GB and more.** The viewer keeps its index of a file in a cache, so a
  file opened before is back at once, and shows the start of a new file while the rest is indexed. A structure index
  finds elements far into the file without reading from the start, every row of files with billions of lines is
  reachable, and a scroll rail covers the whole file. Edits that fit are written into the file itself, guarded by a
  journal, instead of copying the whole file. [More](../guides/edit-xml/large-files.md)

- **Large File Viewer: search, filter and profile records.** The search lists hits while it runs, on several threads;
  F3 goes on past the list, **Count All** counts every hit, and the search can stay inside an element or look only in
  names, attribute values or text. In the Structure tab, records can be filtered by conditions or an XPath
  expression, and the matches exported or extracted as an XML file of their own. The statistics now profile the
  values of every path and attribute (types, lengths, frequent values), filter by a frequent value, generate an XSD
  from the file, and are kept in the cache. Bookmarks remember their place in the file, and Alt+← / Alt+→ go back
  and forward through rows and Structure elements. [More](../guides/edit-xml/large-files.md#structure-xml)

- **Filter the records of any file on the command line.** `fxt-cli query --records /shop/orders -e "total > 100"
  big.xml` tests every record of a file of any size with an XPath condition and writes the matches as they stand in
  the file; `--count` only counts them, `--threads` uses several threads. [More](../automate/cli-validate.md#records-of-a-large-file)

- **FinDatEx: a complete check of EMT, EET, EPT and TPT files.** The FinDatEx extension now checks a template file
  for the regulation it is made for: tick the profiles under **OPTIONS** (TPT: Solvency II, NW 675, SST, IORP; EET:
  the SFDR, MiFID and IDD profiles a file declares; EPT: PRIIPs KID, UCITS KIID) and mandatory fields are errors,
  conditional fields follow the instrument's CIC code, and fields TPT V8 no longer maintains must be empty. About 80
  cross-field rules join in - position weights that add up to 1, cash ratio, net assets against share price,
  interest rate type and coupon, dates, the Article 8 / 9 and PAI fields of the EET. Every finding has its rule id
  and its instrument in the PROBLEMS panel. Also new: the older versions EMT V4.2, EET V1.1.2 and EPT V2.0, real
  ISO 4217 currency codes, NACE codes, LEIs of underlying issuers, fund issuers and custodians, and files whose
  header stands below title rows or names its columns by field number. [More](../industry/findatex.md)

- **FinDatEx: quality score, reports and Excel files checked directly.** After a check the FinDatEx panel shows a
  quality score from 0 to 100 % (mandatory fields, format, code lists, cross-field rules, profiles). **Export Excel
  Report…** writes every finding, the field coverage and the checked data with each finding marked on its cell;
  **Check Report (HTML)** shows the same as a page. **Check Excel Template File…** opens a workbook - the template may
  be on any sheet - and checks it at once, and a finding's line is the row in Excel. **Check with Online Lookups**
  also asks GLEIF and ESMA FIRDS / OpenFIGI and compares the issuer's name and country and the instrument's
  currency with the registers. [More](../industry/findatex.md#score-and-reports)

- **FinDatEx: whole folders and the command line.** **Check Folder…** in the FinDatEx panel checks every CSV and
  Excel file of a folder and writes one report: a line per file with its score, every finding, and the files that
  are no template files. The same check runs as `fxt-cli findatex FILE|DIR…` with `--profile`, `--online`,
  `--report` (Excel or HTML) and JSON output - exit code 1 when a file has errors.
  [More](../automate/cli-validate.md#findatex)

- **The Large File Viewer no longer freezes on long data.** Rows full of Base64 data or other long values without
  spaces kept the window busy for many seconds while the viewer coloured them (a 1.37 GB file: over 30 seconds).
  The colouring now takes milliseconds per screen. [More](../guides/edit-xml/large-files.md)

- **The Large File Viewer says when memory runs out.** A search, statistics scan or other job of the viewer that ran
  out of memory left its progress bar running forever. The job now ends and the status line says that memory was
  not enough. [More](../guides/edit-xml/large-files.md)

- **Opening an export no longer ends in an error when no program handles its type.** After an export, **Open** shows
  the file selected in its folder instead and says why, rather than an error dialog. [More](settings.md#after-an-export)

- **PK-Meldewesen: the rule report as an audit-proof PDF.** **Rule Report (PDF/A)…** in the PK-Meldewesen panel
  saves the QMV rule report as PDF/A-3, the archival format: every font embedded, no scripts, page header and page
  numbers, overview in portrait and the long tables in landscape. Optionally the PDF also carries the check data with
  the SHA-256 fingerprint of the checked file, the report XML itself as an attachment, and a digital signature (PAdES)
  with your certificate, with a time-stamp from a time-stamp server if you like. [More](../industry/pk-meldewesen.md)

## 3.9.2 (2026-12-10)

- **The memory slider knows the installed memory.** In the installed application the installed memory could not be
  read, so Settings → Appearance → Memory offered up to 64 GB on any computer, and the question for large files could
  suggest more memory than the computer has. Both now stop at the installed memory. [More](settings.md#memory)

- **Fast rendering on Windows again.** 3.9.1 made the rendering setting take effect on Windows - and with it an old
  rule that chose the slow software rendering for integrated graphics (most office laptops), where Direct3D had
  always worked well: the Graphic view of a large report could stall for seconds. **Auto** now means hardware
  rendering on Windows, as on macOS; a render error still switches to software rendering for a few starts.
  [More](settings.md#rendering-mode)

## 3.9.1 (2026-12-10)

- **Choose the Schematron phase.** When the bound Schematron declares phases, the Validation panel shows a
  **Phase** box below the Schematron row: the schema's default, all patterns, or one phase. The choice is remembered
  for the Schematron file and used by every validation with it (panel, F8, validate while typing, batch). On the
  command line, `fxt-cli validate --phase NAME` picks the phase and `--param name=value` sets a schema parameter
  (`<param>` of ISO Schematron 2025). [More](../guides/validate/schematron.md#phases-parameters-and-diagnostics)

- **Schematron: clearer messages and errors.** The space between the parts of a message is kept
  (`<value-of select="@id"/> <value-of select="@total"/>` read "o1-5"); the texts of an assert's diagnostics follow
  its message. A Schematron that does not load says why - for example an unknown abstract rule or an XPath syntax
  error - instead of "may not be valid XML", and a phase that activates an undefined pattern or an assert naming an
  undefined diagnostic is now reported instead of silently checking less.
  [More](../guides/validate/schematron.md#phases-parameters-and-diagnostics)

- **An Excel file opened by mistake becomes XML.** Opening a workbook (`.xlsx`, `.xls`) showed it as unreadable
  characters. Now the application asks: **Import as XML…** opens the Spreadsheet Converter with the workbook
  already chosen. A PDF offers the PDF preview, other binary files (archives, images, Office documents) ask before
  they open as text. [More](../guides/convert.md#xmlexcelcsv-converter)

- **Maximum memory is a slider.** Settings → Appearance → Memory sets the limit with a slider: **Automatic** at
  the left end, then 1 GB steps up to the installed memory. [More](settings.md#memory)

- **More memory for large files, right from the question.** A file of 50 MB or more asks how to open
  it; that message now names the memory limit the file needs and has **Increase Memory…**, which opens
  the memory setting directly (Settings → Appearance → Memory, takes effect after a restart).
  [More](settings.md#memory)

- **Minified files open without a pause.** A document on one very long line opens in the Tree view, as
  before, but the hidden text editor no longer measures that line first: an 18 MB file kept the window
  busy for about 4 seconds.

- **PK-Meldewesen: you always see where you are in the rule report.** A sidebar lists every VRG with its rule
  groups and marks the current place while you scroll; in the findings table the row of the current VRG and rule
  group stays at the top, and in "All results" the open VRG and group stay in view. A click in the sidebar jumps
  there. Reports the application makes (PK, regulatory, FundsXML data quality) now run their own script in the
  preview - filters and navigation work there too - still without network access.
  [More](../industry/pk-meldewesen.md)

- **PK-Meldewesen: a new look for the rule report.** A compact header with search and actions, the result first
  (errors, warnings, what to do), a heatmap of the errors per VRG and rule group, and all findings in one table
  with filters for errors / warnings, VRG and rule group. Printed, it is an A4 protocol with the report data at the
  top, numbered chapters and the report, reference date and page number on every page. A link to a section, a
  finding or a rule lands below the sticky header and the table head (rules of the catalogue were hidden behind it).
  [More](../industry/pk-meldewesen.md)

- **PK-Meldewesen: the rule report passes the HTML check.** Opened in the editor, the HTML rule report got two hints
  for skipped heading levels (an `h4` and an `h5` after an `h2`); its headings now follow one another.

- **The Query Console no longer freezes on a large document edited in the grid.** To show its default-namespace
  switch it read the whole document; after grid edits in a large file that meant writing the whole model back into
  the text on every check while typing (10 to 18 seconds for a report of 4 million lines). It now reads only the
  start of the text.

- **PK-Meldewesen: `x0` counts as "Not applicable".** The code `x0` - "Not applicable" in the taxonomy's NACE lists -
  was taken for a reported value, so PK_258 asked to leave the issuer sector of a category 0 / 9 look-through row
  empty although it held `x0` (and PK_270 / PBV49 could fire the same way). Now `x0` is treated like the text "Not
  applicable" in every rule where that is allowed.

- **ISINs the document declares as such are checked even when they are no ISIN.** Check Identifiers Online found an
  ISIN by its form, so a value with a wrong check digit was skipped without a word. Now a value in an `ISIN` element,
  or in PK-Meldewesen `Wert_C1010PK` / `Wert_C0010PK` whose type of code (`Wert_C1020PK` / `Wert_C0020PK`) says ISIN,
  is an error when it is no valid ISIN (rule `ISIN-INVALID`, checked locally). The PK rule check gets the matching
  additional rule `INT_LTISIN` for the look-through, as `PK_VA22` for the positions.
  [More](../industry/identifier-lookup.md)

- **Format, Minify and Sort Keys say when they change nothing.** On an already formatted document a short notice says
  so; on a document that cannot be read (XML that is not well-formed, JSON with a syntax error) the notice names the
  line, the column and what is wrong. Before, nothing visible happened in either case.

- **The rendering setting works on Windows and Linux.** Settings → Appearance → RENDERING (Auto / Hardware /
  Software) and the switch to software rendering after a graphics error had no effect there: the graphics pipeline
  was already chosen before the setting was read, so a machine whose graphics card failed kept failing at every
  start. The application now starts through a launcher that reads the setting first, as the macOS package already
  did. [More](settings.md#rendering-mode)

## 3.9.0 (2026-12-08)

- **ISO Schematron 2025.** Schematron now runs on SchXslt2 and knows the 2025 edition: `sch:group` (every rule
  fires), `@severity` (info / warning / error / fatal, shown as such in PROBLEMS), `@visit-each`, libraries
  (`sch:library`, `sch:rules`, `extends href`), schema parameters and typed variables. Completion, Properties, the
  live check, Quick Fixes, the Schematron documentation and the debugger understand them too. Before, a group was
  silently ignored. Existing schemas keep working, also those that use `xs:` without declaring it. In `.sch` files
  element completion now offers the children of the element at the caret (it only ever offered `schema`).
  [More](../guides/validate/schematron.md#iso-schematron-2025)
- **A schema that is not found is shown clearly and loaded with one click.** When a document refers to a schema
  that cannot be found, a bar above it names the schema and the reason, with **Locate File…** (remembered in the
  Schema Library), **Download** / **Try Again** and **Schema Library…** - no dialog. The status bar says
  "name.xsd missing", PROBLEMS lists it at the reference, and validation no longer says "no schema bound".
  [More](../guides/validate/xsd.md#when-the-referenced-schema-is-not-found)
- **Errors in plain words.** Every failure gets a message that says what happened and what to do: a missing file,
  a file locked by another program, a full or read-only drive, denied access, a document that is not
  well-formed, a network problem, too little memory. Errors nobody expected - until now only written to the log
  - show a notice at the bottom right with **Details** and **Send error report…**, once per error and session.
  When memory runs out, the notice links to the memory setting. [More](faq.md)
- **Saving a complex type in the type editor works again.** Ctrl+S in a type editor tab failed every time with an
  internal error, and the type could have been left empty. The edits are saved into the schema as they should be.
- **The Tree view of a large XML document opens at once.** From 20,000 shown nodes on, the root and its children
  are expanded and deeper levels are built when you expand them - before, every node was built at once (5.6 s and
  4.7 GB of memory for a 126 MB file). What you expanded stays expanded after an edit.
  [More](../guides/edit-xml/large-files.md)
- **No pause after opening a very large file.** The badges in the editor header read only the start of the
  document instead of its whole text (a 197 MB file held the window up for about 3 seconds).
- **Unreachable schema imports wait 8 seconds, not 30.** An `xs:import` or `xs:include` on a server that cannot be
  reached (firewall, offline) held the first validation up for the full connection timeout (29 s in one report);
  schema downloads now give the connection at most 8 seconds. [More](../administer/offline.md)
- **Open from URL takes file addresses and paths.** A `file:` address or a plain path opens the local file; other
  addresses (`ftp:` …) get a message saying that only http and https can be fetched - before, a `file:` address
  failed with an internal error.
- **Empty arguments in the MCP server.** An optional argument given as `""` counts as not given. Small models fill
  arguments they do not need with an empty string; `schema_describe` took `"attribute": ""` as an attribute
  named "" and answered that the element has no such attribute instead of describing the element.
- **Wrong names in `fundsxml_describe`.** When no element has the last name of a path
  (`.../Position/Security`, `DirectReporting/EMT_V1_0`), the answer lists the elements a search for that name
  finds (`named_like`), with their deprecation. The nearest existing path is also found when the path starts
  wrong: `/FundsXML4/Portfolios/Portfolio/Positions/Position/...` points to the position of a fund and its
  children instead of to the root.
- **Stricter guesses in `schema_describe` and `fundsxml_describe`.** A guessed path is described as another
  element only when all its names occur, in order, in that element's path (in `schema_describe` the root
  aside, which a guess may get wrong). `Position/Prices/Price/NavPrice` is
  no longer answered with `Position/Bond/OtherPrices/Price/NavPrice`, which lacks `Prices`; it is offered among
  the similar paths.

## 3.8.0 (2026-12-04)

- **Guessed paths in the MCP server.** `schema_describe` and `fundsxml_describe` no longer stop at a path that
  does not exist: a guess close to exactly one element (`/FundsXML4/RedemptionAllowance/Period`,
  `Asset/AssetDetails/Bond/Issuer/LEI`) describes that element and says so in `requested_path`; otherwise the
  answer lists `similar_paths`. In `fundsxml_describe`, the codes of child elements come with their meaning.
  [More](../automate/mcp-server.md)
- **Software rendering after a drawing error is no longer permanent.** With rendering set to **Auto**, one error of
  the graphics pipeline used to keep the computer on the slower software rendering for good. Now hardware rendering
  is tried again after five starts; only a second error keeps software rendering.
  [More](settings.md)
- **MIC codes in the identifier check.** Market identifier codes (ISO 10383) are checked too: **Check Identifiers
  Online**, the identifier checker of the FundsXML, ESMA Reporting and KAG-Meldewesen panels (**Look up in the MIC
  list**), optionally every validation, and `fxt-cli mic` / `validate --mic`. MICs are found in FundsXML `StockMarket`
  and `Exchange`, MiFIR/EMIR `TradVn`/`TradgVn`/`MIC` and AIFMD market codes; a MIC not in the list is an error, an
  expired one a warning. The public list is downloaded from www.iso20022.org and renewed after a week - no code of a
  document leaves the computer. Settings → MIC list, policy `mic.allowed`.
  [More](../industry/identifier-lookup.md#mics-market-identifier-codes)

- **Sitemap for the HTML documentation.** With a site address (*Site URL* on the Documentation page,
  `--site-url` in `fxt-cli xsd-doc`), the generated site gets a `sitemap.xml` for search engines: the start page,
  the type lists, the data dictionary, the schema diagram and every named complex and simple type. The element
  pages are left out. [More](../automate/cli-transform.md#xsd-doc)

- **Schematron code lists.** A code list a Schematron loads with `doc()` or `document()` that is missing is now
  reported with the path where it was looked for (next to the Schematron), not a path in the application's folder.
  A code list given as a URL is no longer read as an empty document - which made every value "unknown" - but
  reported, with how to make it available: next to the Schematron, or mapped in the Schema Library.
  [More](../guides/validate/schematron.md#troubleshooting)

- **Better answers from small AI models.** *Ask AI* in the Query Console no longer offers a query that finds nothing
  and uses names the document does not have: the model gets the names back with look-alikes and tries again. The
  outline sent to the model always contains the elements the question names and shrinks to fit the request instead
  of being left out; the model is told to use only names
  from it and to answer "how often" questions with counts, most frequent first. When the provider read only part of
  a request (Ollama with its default context length), the AI panel says so. The reasoning of thinking models
  (`<think>`) no longer counts as an answer. [More](../guides/ai-assistant.md#local-models)

- **10 more FundsXML data-quality checks for the core data.** *Run Data Quality Checks* and every validation of a
  FundsXML document now also check elements together that the schema checks only one by one: AssetType is a known
  code and matches the asset details and the position details, amounts marked isFundCcy (isShareClassCcy,
  isSubfundCcy) are in that currency, SingleFundFlag matches SingleFund or Subfunds, share classes start after their
  fund, distributions are paid after ex and record date, a fee's minimum is not above its maximum; hints for
  incomplete coupons and security positions without units or nominal.
  [More](../industry/fundsxml.md#data-quality-checks)

- **FundsXML schema knowledge for AI agents.** With the FundsXML extension on, `fxt-cli mcp` offers
  `fundsxml_find_element`, `fundsxml_describe`, `fundsxml_map_field`, `fundsxml_overview`,
  `fundsxml_modelling_guide`, `fundsxml_changes`, `fundsxml_skeleton` and `fundsxml_coverage`: where a value goes,
  what is allowed at a path, which element carries a TPT, EMT, EET or EPT datapoint, how FundsXML models references
  and look-through, what a version changed, a validated minimal document to start from, and how completely a document
  fills its core records (funds, share classes, positions, assets, ...) and its template datapoints - from the published schema of the active version. Plugins can add such tools too
  (`PluginContext.addAiTool`; documents are read by the application through `documentInputs()`).
  [More](../industry/fundsxml.md#schema-knowledge-for-ai-agents)

- **Minified files open in the Tree view.** An XML, JSON or YAML file with a line of 50,000 characters or more
  no longer blocks the window while the text editor lays the line out (three times 4.5 s on a Mac for a 100,000
  character line). It opens in the Tree view, and a bar offers to format it - then the text shows - or to show
  the text as it is. Pasting such a line into the text view switches to the Tree view the same way (an 8 MB
  minified JSON pasted into a new document froze the window). [More](../guides/edit-xml/large-files.md#opening-a-file-in-the-viewer)

- **Fixes.** Copy Node (XML) on a repeating group in the grid copies every member, not only the first
  ([More](../guides/edit-xml/grid.md#copy-xpath-copy-node)). A remote schema import that cannot be reached no longer
  costs the connection timeout on every validation (21 s each in one report). A Schematron 1.5 or other non-ISO
  file is named as such instead of failing to compile. Sorting a JSON grid column that is already in order is no
  longer reported as a failed command. The XSD diagram draws only on the user-interface thread (two Macs reported a
  drawing error right after opening the Graphic view). The names for screen readers no longer walk the hidden
  content of every open tab after each layout change - with many documents open that blocked the window for up to
  4 seconds. Switching a large JSON or XML file to the Text view tints at most 200 lines of the selected node (the
  root of a 5,889-line JSON file froze the window for 10 s). When this user may not write to the folder the
  application is installed in, an update is no longer downloaded first and then refused with "Failed to launch
  updater script": the update dialog says so at once and points to the download page.

## 3.7.0 (2026-12-01)

- **Fixed: generating the HTML documentation deleted everything in the chosen folder.** Up to 3.6.0 the
  generator emptied the output folder first - choosing the desktop deleted the files on it. Now it deletes
  only what an earlier documentation run wrote there (listed in `.fxt-documentation`). For a folder with
  other files you are asked to use a new subfolder or to write into the folder, keeping its files; the
  command line refuses such a folder unless `--allow-non-empty` is given.
  [More](../guides/design-schemas/documentation.md)
- **Fixed: the first HTML preview on macOS no longer freezes the window.** Opening the first HTML preview
  (transform output, HTML or Markdown preview) loaded the WebKit library while the window waited: about two
  seconds on an Intel Mac, half a minute in one reported case. The library is now loaded in the background
  shortly after the start.
- **Clear Temp Folder asks first and deletes only FreeXmlToolkit's own files.** It used to delete every
  file directly in the temp folder, also those of other programs. Clearing the cache no longer follows a
  link to a folder elsewhere.
- **The Properties pane opens faster.** Sections a document type does not use are only built into the window when
  they are first needed; the pane starts with about a sixth of its former elements, which matters most on slow
  computers.
- **Properties pane for log files.** The pane reads log entries in the common formats - Log4j, Logback, Spring
  Boot, java.util.logging, syslog, access logs and JSON lines - and shows the entry at the caret with its fields,
  its exception with the cause chain, stack frames that open the source file, the entries with the same request
  id or thread, the time since the entry before and durations named in the message. The log's errors and warnings
  appear in PROBLEMS, grouped by message, and the overview jumps to the next error or the most frequent ones.
  [More](inspector.md#log-files)
- **Properties pane for text files.** For plain text the pane shows the character at the caret with its Unicode
  name (no-break spaces and other invisible characters become visible), the value there - a URL, a file path, an
  ISIN or LEI with its check digit, a date - with an action, the entry of a properties / ini / env file (key and
  value editable, keys set twice) or of a log (time, level, next error), and the file's encoding, line endings and
  indentation with one-click cleanups and "Open as YAML / XML / JSON". [More](inspector.md#text-files)
- **Markdown: Preview and Properties pane.** Markdown files get a rendered **Preview** (tables, task lists, code,
  images), in which a click selects the element. The Properties pane shows the element at the caret - a heading,
  link, image, code block, table cell, task, the front matter - and edits its parts (level, anchor, link target,
  language, alignment, done mark) in place; it shows where links point and offers the outline. Markdown is checked
  while typing: missing files and anchors, images without alternative text, undefined references, skipped heading
  levels and more. [More](inspector.md#markdown-files)
- **Properties pane for CSV.** For a `.csv` / `.tsv` file the pane shows the cell at the caret instead of reading
  the file as XML: its value and its row (both editable, quoted as needed), the column's profile (kind of values,
  fill rate, range), and the file's delimiter and header row, which can be corrected. CSV files are checked while
  typing - rows with the wrong number of fields, unclosed quotes, values that do not fit their column, invalid
  dates and identifiers. [More](inspector.md#csv-files)
- **Properties pane for YAML.** Files with several documents (`---`) are now checked document by document
  against their schema - before, the schema did not describe any value of such a file. A new **YAML** section
  shows how a value is written and read, anchors with their aliases, what a merge key (`<<`) inherits and
  overrides, and quotes a value YAML would misread in one click; the overview binds a JSON Schema with a
  `yaml-language-server` comment. YAML is checked while typing, with hints on `on`, `010`, `1.10` and similar
  values. [More](inspector.md#yaml-files)
- **Properties pane for JSON Schema.** In a schema document the pane shows what a value is - a property, a
  definition, a keyword - with the schema's keywords to edit and add, a **Required** switch, where a `$ref` points
  and who uses a definition, a sample value and the JSON Pointer. Schemas are checked while typing against their
  meta-schema (offline) and for broken references, required names without property, defaults that break their own
  schema and more. [More](inspector.md#json-schema-files)
- **Properties pane for HTML.** The pane reads an HTML page the way a browser does and shows the element at the
  caret - or the one clicked in the Preview - with its attributes (edited in the text, nothing else changes), its
  text, what its links point to, who refers to its id, the CSS rules that match it, and a page overview with the
  heading outline. HTML pages are checked while typing: parse errors, duplicate ids, broken anchors, missing files
  and images without `alt` appear in PROBLEMS. [More](inspector.md#html-files)
- **Properties pane for XQuery.** In a query document the pane now shows the construct at the caret instead of
  reading the query as XML: variables with where they are used, functions with callers and calls, built-in
  functions with their description and signatures, keywords, imports and namespaces, and a module overview.
  The check while typing lists its findings in PROBLEMS, together with hints such as unused variables or a call
  with the wrong number of arguments, and the DEBUG section sets the line's breakpoint.
  [More](inspector.md#xquery-files)
- **Properties pane for XProc.** For a pipeline the pane describes the selected step with its ports and options
  (XProc 3.0), offers the missing options, checks expressions and value templates, and an **XPROC** section shows
  how the step is connected - where each input comes from, also the implicit default readable port, and who reads
  each output - with the pipeline's steps in order on `p:declare-step`. Pipelines are now checked while typing:
  XML Calabash compiles them without running them, and static errors appear in PROBLEMS with their line.
  [More](inspector.md#xproc-files)
- **Properties pane for Schematron.** For a Schematron schema the pane describes the selected element and its
  attributes (ISO Schematron and SQF), offers the missing attributes, checks expressions, and edits the message of
  an assertion or report as text with `{xpath}` for `sch:value-of`. A **SCHEMATRON** section shows what the
  element is connected to - rules with the same context in a pattern (which never fire), Quick Fixes,
  diagnostics, phases, abstract patterns, uses of variables and prefixes - and **DEBUG** sets breakpoints.
  Schematron files are now checked while typing; the findings appear in PROBLEMS. [More](inspector.md#schematron-files)
- **Properties pane for XSLT.** For a stylesheet the pane describes the selected instruction and its attributes
  (XSLT 3.0), offers the missing attributes, checks XPath attributes and value templates, and a new **XSLT**
  section shows what the instruction is connected to - modes, priorities, rules with the same pattern, callers,
  uses of functions, keys and variables, included modules - across all modules, each a link. **DEBUG** sets the
  breakpoint on the instruction with its condition and shows the last run's coverage. For every XML document the
  header and the copied XPath keep namespace prefixes, the Text view selects the element under the caret when
  several share a line, and PROBLEMS covers every line of a start tag. [More](inspector.md#xslt-files)
- **Schema edits keep your formatting.** An edit from the Properties pane, the Tree or the Graphic view no longer
  rewrites the whole XSD in the serializer's layout (4-space indentation, its attribute order, an added XML
  declaration): only what changed is written into the text, new elements get the file's indentation, and in the
  Text view the edited node stays selected. [More](../guides/design-schemas/text-view.md)
- **Properties pane for XSD.** The pane shows what defines a node first and its path and the view settings last;
  default / fixed / nillable and abstract / block / final / substitution group / mixed have sections of their own,
  and USED IN is one too. A new **DEFINITION** section edits restriction and extension bases, list item types,
  union member types, key / unique / keyref selectors, fields and refer, assertions, alternatives, imports and
  includes, notations, open content and group references. Ref and substitution group are picked from the global
  elements, block and final are checkboxes, the wildcard namespace offers `##any` / `##other` / …, and a simple
  type can be made final. PROBLEMS lists the problems on the node's start tag, and the header shows the relevant
  type and the ancestors. [More](inspector.md#xsd-files)
- **Properties pane for JSON and YAML.** The pane now follows the caret in the Text view too. A value that does
  not fit its type is not saved silently any more - the pane says why - and a check against the JSON Schema
  follows the typing (type, allowed values, limits, lengths, pattern). A **Type** row converts a value, booleans
  and `enum` values are picked from a drop-down, PROBLEMS lists the value's validation problems, missing
  required properties are shown in red, the header shows the ancestors, and VALUE and JSON SCHEMA (with the
  description as text) come first. [More](inspector.md#json-files)
- **Properties pane laid out for editing XML.** For an XML element the pane now starts with what you edit:
  **PROBLEMS** of the element (click = show it), **VALUE**, **ATTRIBUTES** and **CHILDREN & SIBLINGS**; the node
  path and the schema declaration follow at the end. Enumerations and booleans are picked from a drop-down, the
  value check follows the typing, attribute values that do not fit the schema get a warning, missing required
  children are shown in red, a nillable element gets a **nil** switch, an empty element offers its default, and
  the header shows the ancestors as links. Collapsed sections stay collapsed. [More](inspector.md#xml-files)
- **Entry helpers in the Properties pane.** The grid's Siblings / Children / Values lists are now in the
  Properties pane, in the Text and Tree views too: a new **SIBLINGS** section (click = insert after the selection,
  right-click = before / at the end), and **VALID CHILDREN** marks required elements and greys out the ones that
  cannot occur again. For JSON with a bound JSON Schema the pane lists the properties and allowed values the same
  way. The grid's Entry Helpers side panel is gone - the Properties pane replaces it. [More](../guides/edit-xml/properties.md)
- **Minified JSON stays responsive.** A JSON or YAML document with a very long line (minified, several MB) no
  longer freezes the window: lines over 20,000 characters are shown without colours, and the hover tooltip is off
  while a line is longer than 10,000 characters.
- **Large RELAX NG schemas bind instead of running out of memory.** Binding DocBook or TEI (RELAX NG) filled the
  memory for minutes and left the application broken. Such a schema now binds and validates within seconds, without
  auto-completion; schemas that fit keep it. [More](../guides/validate/dtd-relaxng.md#what-you-get)
- **Network errors in words.** Every failed connection - update, Open from URL, FundsXML download, schema imports,
  Schema Library and SchemaStore, Saxon download, GLEIF / ISIN lookups, AI providers, error reports, the command
  line - says what happened (proxy sign-in, certificate, unknown server, timeout, HTTP status) and what to do,
  instead of Java's bare message; the original stays in the technical details. A failed update check is no longer
  reported as "up to date". [More](../administer/updates-and-network.md#error-messages)
- **"+" on a whole table column stays quick.** Opening every complex cell of a selected column in the grid laid the
  whole table out again for each cell; on large tables one key press took up to a minute. It is one pass now.
- **Settings open faster on slow computers.** The page shows its first section at once and adds the others one per
  frame, instead of styling and laying out all of them before anything appears.

## 3.6.0 (2026-11-27)

- **FundsXML documents.** **Documents (Linked & Embedded)** in the FundsXML panel lists the prospectuses, KIDs and
  reports a FundsXML file links to or embeds, opens links, saves embedded documents, embeds a file (as a new document
  or in place of a link) and replaces an embedded one by a link - each change one undo step.
  [More](../industry/fundsxml.md#documents-linked-and-embedded)
- **FundsXML schema errors in the Problems panel.** **Validate active document** lists the schema errors in the
  Problems panel instead of only counting them, and a FundsXML document without a schema reference that resolves is
  bound to the active FundsXML schema, so F8, live validation and auto-completion use it too.
  [More](../industry/fundsxml.md#quick-validate-your-xml)
- **Fewer false FundsXML data-quality warnings.** Assets used only by look-through positions count as used, an
  ESTIMATED and an OFFICIAL net asset value of the same day are no longer added together, and a matured instrument is
  compared with the date of the portfolio that holds it, not with the file's content date.
- **Behind a company proxy.** HTTPS works behind a proxy that inspects traffic with a company root certificate:
  the certificates of the Windows certificate store or the macOS keychain are trusted (**Settings → Network &
  Security → Trust the certificates of the operating system**, on by default). The proxy sign-in with the Windows
  account uses Kerberos where the proxy offers it, and a refused sign-in is explained in plain words. ESMA FIRDS
  lookups are retried after a gateway error. [More](../administer/updates-and-network.md#network)
- **Large HTML results do not block the window.** An HTML result over 1 MB opens as text; the Preview offers **Show
  anyway** and **Open in browser**. Query Console results over one million characters are shown shortened - Copy
  and Save still take the whole result. [More](../guides/transform-query/run-xslt.md)
- **Scenario checks with HTML results.** HTML output that is not well-formed XML is compared line by line, so such a
  check can pass, and **Differences** shows them. [More](../guides/projects.md#regression-checks)
- **Your file stays as you wrote it.** A grid, Tree or Properties edit keeps the `<!DOCTYPE …>` declaration and
  attributes on lines of their own; saving a schema no longer adds `elementFormDefault="qualified"` /
  `attributeFormDefault="unqualified"` when it did not declare them.
- **Fixes in the editors.** Step Over on a local `xsl:variable` in the XSLT debugger stays in the loop body;
  Ctrl+Z / Ctrl+Y work in the complex type editor; previewing the same PDF again refreshes its tab instead of opening
  another; the **Change** buttons of the input rows in the Transform, Validation and PDF/FOP panels and on the Sign &
  Encrypt page work again; when transform runs overlap, only the latest one shows its result; switching on *Display
  as Table* for tens of thousands of records takes a second instead of minutes; the selected row of a table (for
  example in the FundsXML Documents dialog) is highlighted again.
- **Schema documentation.** The PDF shows the schema overview diagram again, the child table shows a child's own
  example values, the HTML documentation's search and language switch work when it is opened from disk, and very long
  texts no longer stop the Excel data dictionary. [More](../guides/design-schemas/documentation.md)
- **More German texts** in the editor, panels, dialogs, diagram, grid, debugger, XSD quality checks and comparison.
- **Website and contact** - [freexmltoolkit.org](https://www.freexmltoolkit.org) and office@freexmltoolkit.org - in the
  About dialog and the installation packages.
- **Generate XSD from XML gives a usable schema.** All occurrences of an element are put together, so repeated
  elements keep their children, attributes and type. What is missing somewhere becomes optional, what repeats becomes
  `maxOccurs="unbounded"`, a type fits every value seen (`id="1"` is a number, no boolean), children stay in document
  order, and several files are merged into one schema. Every sample is valid against the schema generated from it.
  [Generate a schema from XML](../guides/design-schemas/generate-from-xml.md)
- **Settings open without a pause.** On Windows the window could freeze for several seconds when the Settings page
  was opened for the first time: the installed fonts were measured for the editor font list at the same moment, and
  JavaFX handles fonts one at a time. The fonts are now looked at only when you open that list, and the result is kept
  for the next start.
- **Templates stay out of your document folders.** When Windows opened an XML file with FreeXmlToolkit, the
  application created a folder `release/examples/templates` next to the file and put its templates there. Templates
  now always live in `.freeXmlToolkit/templates` in your home folder (or the folder chosen under **Settings →
  Editor → Templates**); templates saved by earlier versions are taken over once. A `release` folder that appeared
  next to your files can be deleted - check it for templates of your own first.
  [Templates](../guides/edit-xml/templates.md#set-the-templates-folder)
- **"Open With" works on macOS.** Opening an XML or JSON file from Finder (double-click, **Open With**, dropping it
  on the Dock icon) now opens it in the editor, and **Make Default** no longer fails. The log is written to
  `.freeXmlToolkit/logs` in your home folder on every system, whatever folder the application was started from.
- **The documentation moved** to [freexmltoolkit.org/docs](https://www.freexmltoolkit.org/docs/); old links are
  forwarded. Pages that had no pictures got screenshots.

## 3.5.0 (2026-11-22)

- **A new logo.** Two tag brackets, blue and orange, form the X of XML. The application, its window and taskbar
  icons, the splash screen, the welcome page, the About dialog and the installers show it. Windows gets its icon in
  nine sizes from 16 to 256 px (the taskbar used to scale one large image down), macOS an icon on Apple's icon grid,
  Linux icons from 16 to 512 px. [Brand guidelines](https://github.com/karlkauc/FreeXmlToolkit/tree/main/release/brand)
- **New icons show up right away.** After an update, and after registering or removing file types, Windows is asked
  to refresh its icon cache, so the taskbar pin, the Start menu and associated files show the new icon; on macOS the
  updated application is registered again, so Finder, Dock and Launchpad drop the old one. This works from the update
  *after* this release on: when updating from 3.4.0, restart Explorer (or sign out and in) on Windows, or run
  `killall Dock` on macOS, if the old icon stays.
- **One colour scheme throughout.** The last controls of the old look - the blue buttons in the schema overview, the
  folder comparison and the large-file window, and the hover frame of the status bar fields - now follow the accent
  colour and the dark theme. The splash screen is navy like the rest of the window chrome.
- **Schema documentation in the new colours.** The generated HTML, PDF and Word documentation and its diagrams use
  the colours of the application. On the diagram page the background covers the whole diagram, and zooming with the
  mouse wheel, dragging and *Fit to screen* work again.
- **New documentation.** The documentation is ordered by task and reader: Get started (with a 15-minute
  [first steps](../get-started/first-steps.md) tutorial and a page for people
  [coming from another editor](../get-started/coming-from-another-editor.md)), Guides, Industry standards, Automate
  (with [CI recipes](../automate/ci-recipes.md)), Administer, Reference (with a [glossary](glossary.md)) and Extend.
  Large pages are split into one page per task. Old links keep working, and the help links in the application open
  the new pages.

- **Saxon HE 13.1 next to the bundled Saxon.** *Settings → XSLT Processors → Add Saxon HE 13.1* downloads the
  newest Saxon HE (XSLT 4.0 preview features) and adds it as a processor for the Transform panel, scenarios, batch
  runs, the PDF/FOP panel and `fxt-cli transform --processor`. It runs in its own process with the application's
  Java; everything else stays on the bundled Saxon HE 12.10, which XProc needs.
  [More](../guides/transform-query/external-processors.md#saxon-he-13)
- **Bookmarks.** Mark lines in any text editor (Ctrl+F2 or a click left of the line number), give them a name,
  number up to nine of them for Ctrl+1 … Ctrl+9, and move between them with F2 / Shift+F2 - across files. They
  follow your edits, survive a restart, find their line again when the file was changed outside the editor, and
  show as marks over the scroll bar. The new **Bookmarks** activity lists them for all files.
  [More](../guides/edit-xml/bookmarks.md)
- **Stylesheet errors you can act on.** A stylesheet that does not compile lists every error with its position, the
  source line with a `^` under the failing part (the function inside a `select`, a wrong attribute) and a hint;
  "Did you mean" works inside XPath expressions too. XSLT documents are checked while you type: errors are
  underlined and listed in PROBLEMS, an error in an included module names the module. Compile warnings are no
  longer lost.
- **Parameters from the stylesheet.** The Transform panel offers a row for each `xsl:param` the stylesheet
  declares, with its type; required ones must be filled in. Values are converted to the declared type, so `21`
  reaches an `xs:integer` parameter. The Query Console gets fields for an XQuery's external variables, and a `.xq`
  file asks for them once.
- **Start where you want.** A transformation can start at `xsl:initial-template`, a named template, a mode or a
  public function - templates and functions need no input document. On the command line: `fxt-cli transform
  --initial-template` / `--initial-mode`.
- **`trace()` output is shown.** It is listed under the result (Transform panel) or in the Query Console's Trace
  menu, together with `xsl:message` output, instead of going to a console nobody sees.
- **The stylesheet's `xsl:output` is respected.** For its own method, the stylesheet's indent, doctype and HTML
  version win; new **Indent** and **Omit XML declaration** options apply where it says nothing.
- **Show Execution Plan.** Saxon's plan of a query or stylesheet after optimization, in a tab.
- **Complete function suggestions.** Completion now offers all of Saxon's 200+ functions with their signatures,
  only those of the chosen XPath / XQuery version.

- **The document's namespaces need no declaration in the Query Console.** Its prefixes are declared for every query
  (`//fx:Fund` just works), and on a document with a default namespace a **Default namespace** chip makes `//Fund`
  find the elements - the most frequent reason for an empty result. Completion proposes names that match.
- **Hits while typing.** As soon as an expression checks without errors, the line under the input says what it would
  find - *"12 hits"*, *"Result: 42"* or *"No hit"* - before you run it.
- **Cancel and a time limit.** Run turns into Cancel while a query runs; an XQuery stops at once, and a run stops after
  60 seconds (Settings → Queries). A run now evaluates the query once for its text, table and hits (it used to run up to
  three times).
- **XPath 1.0 and older XQuery versions report errors like the rest.** XPath 1.0 errors carry codes and positions and
  say when a function exists only in a later version; the check while typing uses the chosen XQuery version.
- **Query files find their modules.** In a `.xq` file, `import module … at "lib.xq"` resolves next to the query file,
  and an error inside a module names the module and line.

- **A broken document is named as such.** When the queried XML is not well-formed, the Query Console no longer
  shows a confusing query error (XQuery used to say *"the context item is absent"*): it reports an *error in the
  document* with its line and column, and a click opens the document there.
- **`doc()` finds files next to the document.** XPath in the Query Console, in `.xpath` files and in
  `fxt-cli query` now resolves relative `doc()` and `unparsed-text()` paths next to the saved document (it used to
  look in the program's folder), like XQuery already did. When a file cannot be read, a hint explains relative and
  `file:` paths.

- **JSON with long strings.** A string of a few thousand characters in a `.json` or `.jsonl` file no longer stops the
  syntax colouring with an error. In documents over 1 MB the hover no longer reads the whole text at every pause of
  the mouse (it held the window for seconds on very large files); there it shows the problems at the position only.
- **No pause when Settings is the first thing you open.** Settings asked the system for its list of fonts before
  showing the syntax colour preview, which froze the window for seconds on computers with many fonts. The bundled
  editor font needs no list now, and the list is read in the background at start.
- **An update is offered only once its package can be downloaded.** Right after a release is published its packages
  are still being uploaded; an update check in those minutes offered the new version and the download failed.
- **macOS: the updated application starts again on its own.** When the new version came with a newer Java runtime,
  the update was installed but the application could not start it and reported the update as failed. Takes effect
  for updates made from this version on.
- **No second window after a double launch.** Starting FreeXmlToolkit twice in quick succession after it had not
  been closed properly (for example a shutdown with the application open) could open two windows. The second launch
  now always hands over to the first.
- **Windows updates are more patient with virus scanners.** The update helper now waits up to about three minutes for
  a program file a scanner still holds, instead of about one minute; before, it could give up and start the old
  version again.

## 3.4.0 (2026-11-18)

- **Query errors you can act on.** A failed XPath or XQuery shows its error code (linked to the W3C explanation), the
  kind of error and its position; the query line with a `^` under the error; a hint for the usual cause
  (`XPTY0019`, `XPTY0020`, `XPTY0004`, `FORG0001`); and "Did you mean" corrections for unknown functions, variables
  and prefixes, applied with one click. The console checks the expression while you type and underlines errors
  and warnings before you run it, explains an empty result on a document in a namespace, and offers *Ask AI to fix*
  when the assistant is on. In `.xq` / `.xpath` files a failed run is underlined and listed in Problems;
  `fxt-cli query` prints the same and adds `code`, `line`, `column` and `hint` to its JSON. See
  [Query Console](../guides/transform-query/query-console.md#when-a-query-fails).
- **New elements in the Graphic view go where the schema wants them.** Typing or pasting a value into an empty
  table cell (for example `TotalPercentage` of a FundsXML position that has none) used to append the new element
  after all others, which made the document invalid. It is now inserted at its schema position - `TotalPercentage`
  right after `TotalValue`; without a schema the column order decides. *Add Child Element*, *Paste as Child* and the
  entry helpers' Children list do the same. See [Grid](../guides/edit-xml/grid.md).
- **Delete removes exactly what you selected.** In the Tree view of XML and JSON documents **Delete** now removes the
  selected element, property or array item completely (before, it did nothing); an XML element's attributes are rows
  of their own there, and Delete on one removes only that attribute. In the Graphic view, Delete on table **cells**
  removes only those cells' elements, attributes or properties - no empty element is left and the row stays - while
  rows selected on their row numbers go as whole rows; Delete on an attribute row removes only the attribute. In the
  XML, JSON and XSD Tree the next node is selected afterwards, so Delete can be pressed again; one Undo restores
  everything. See [Grid](../guides/edit-xml/grid.md) and [XML Editor](../guides/edit-xml/index.md#tree-view).
- **Typed values in the Graphic view follow the schema exactly.** Decimal values such as FundsXML's
  `TotalPercentage` keep their fraction again under a German (or any other) language - typing `3,5` writes `3.5`.
  Number spinners no longer round, clamp or turn an empty value into 0; date and time pickers keep timezones and
  fractional seconds, always write seconds and never insert today's date. Types derived in several steps, simple
  content (amounts with a currency), lists, unions, durations and the Gregorian and binary types are recognised; every
  editor checks the value against all facets with the validation's engine. A value the schema does not allow is
  written with a notification naming the reason instead of silently. See [Grid](../guides/edit-xml/grid.md#typed-values).
- **Set the position weights of a FundsXML document.** *Set Position Weights (TotalPercentage)* in the FundsXML
  panel computes every portfolio position's share of the net asset value - its value in the currency of the fund,
  share class or segment, two decimals - inserts `TotalPercentage` where it is missing and corrects wrong values.
  A dialog shows what changes first; the document keeps its formatting and one Undo takes everything back. See
  [FundsXML Extensions](../industry/fundsxml.md#position-weights-totalpercentage).
- **Tree and Graphic views follow changes to the text.** When an action changes the document while the Tree or the
  Graphic view is shown - setting the position weights, a Schematron quick fix, *Fix ISIN … in Every Place*, Undo -
  the view shows the result at once instead of after the next switch; the grid keeps its expanded rows, selection
  and scroll position.
- **37 more FundsXML data-quality checks.** *Run Data Quality Checks* now runs 54 checks: units × price and nominal ×
  price against the market value, position weights against their value, exchange rates, FX forwards, duplicate
  assets, transactions and prices, positions whose ISIN or currency differs from the master data, NAV dates after
  the content date or before inception, share-class ratios and dates, country codes and BICs. Every check has a
  severity - error, warning or **hint** (a fund without LEI, an OTC derivative without counterparty LEI): hints do not
  fail a document. The report shows the severity, the Problems panel files each finding under it, and the
  documentation lists an XPath for every check to run on its own in the Query Console. A new analysis snippet shows
  the UCITS 5/10/40 issuer concentration. See [FundsXML Extensions](../industry/fundsxml.md#data-quality-checks).
- **Back to the right line in large documents.** Switching from the Graphic or Tree view to the Text view now puts
  the caret on the selected node in documents of any size; before, documents larger than 8 MB stayed where they were.
- **Problem exports describe themselves.** The Excel workbook exported from the Problems or Validation panel carries
  document properties - title, subject, description, keywords - that name the checked document and sum up its
  counts and filter.
- **Clearer input fields.** Text fields and drop-downs in the side panels and on the Settings cards have a visible
  border that gets stronger on hover and takes the accent colour when focused, so they stand out from the background.
- **No freeze when choosing the editor font.** The font list in *Settings → Editor → Editor font* is measured in the background;
  on Windows with many installed fonts opening it could freeze the window for several seconds.
- **File sizes on the Welcome page.** The recent files show their size next to when they were last changed; a long
  name is shortened instead of pushing the date out of view.
- **Table headers stay in view.** In the Graphic view of XML and JSON documents, the header row of a long table stays
  at the top while you scroll through it (inside opened cells too, stacked below the outer table's header), so you
  always see which column is which - and can still sort, select, move or resize columns there. See [Grid](../guides/edit-xml/grid.md).
- **Know where you are in the Tree view.** While you scroll through the Tree view of an XML, JSON or XSD
  document, a bar at the top shows the parents of the topmost row (`root › section › body`); click one to select
  it and scroll back to it. See [XML Editor](../guides/edit-xml/index.md#tree-view).
- **Validate where you work.** **Validate** (toolbar, F8, Tools menu, *Validate Active Report* in PK-Meldewesen …)
  no longer switches to the Validation page: the problems open in the Problems panel below the editor, the status
  bar shows the result and a short note says *✓ Valid* or how many errors, warnings and hints were found. Project
  and batch validation still use the Validation page, where their per-file results are.
- **Open what you exported.** After every export - Excel, CSV, reports, view images, statistics, submission ZIPs,
  folders of generated files - a dialog says where it was saved and offers **Open** (in Excel, the browser …),
  **Show in Folder** and **OK**. *Don't show this again* switches to a short note with an Open link. See
  [After an Export](workspace.md#after-an-export).
- **Work off large lists of problems.** The Problems panel gets a third counter for **hints** (findings that usually
  need no change: not traded in the EU, registration pending), a **category** filter (document, LEI, ISIN, FMA rule
  groups, extension rules), a **search** field and **grouping** by security / object, rule or category: a security
  that occurs a hundred times is one group. Where ESMA FIRDS knows better, **Fix ISIN … in Every Place** corrects the
  CFI code and issuer LEI in every position at once (one undo step). **Export** writes the shown or all problems to
  Excel with sheets per problem, per object and per rule. See
  [Large lists](../guides/validate/problems.md#large-lists-categories-search-grouping-export).
- **Large HTML reports in the preview.** Scrolling through a very large check report (a 150 MB QMV report gives a
  2.7 MB page) could stop the window from painting with hardware rendering on Windows. The application no longer
  caches a graphics texture for every shape, a report of 1 MB and more offers **Open in Browser** above the preview,
  and an error of the graphics card is noticed: reported anonymously, said once, and with rendering on **Auto** the
  next start uses software rendering. See [Settings](settings.md).
- **See what a long check is doing - and stop it.** The side panels of every extension (ISO 20022, ebInterface,
  FinDatEx, XBRL, KAG-Meldewesen, ESMA Reporting, PK-Meldewesen, FundsXML) show a progress block while a check,
  report or tool runs: a bar, what runs right now (*GLEIF: request 5 of 16 · ESMA FIRDS: request 23 of 87*,
  *Rules: record 12400 · line 310000 of 1800000*, *Step 3 of 4: checking the FMA rules…*), the time so far and
  **Cancel** where the work can stop. **Check Identifiers Online** asks GLEIF and the ISIN services at the same time,
  keeps every answer as it arrives (a cancelled or refused check continues where it stopped), estimates the time left
  for OpenFIGI and suggests an API key when it will be slow. Also in the Validation panel's online stage, the Tools
  menu (a small window) and `fxt-cli lei / isin / validate --gleif --isin` (one line on stderr). See
  [Online Identifier Lookup](../industry/identifier-lookup.md#progress-cancelling-and-continuing).
- **Large reports use far less memory while validating.** "Validate while typing" no longer validates an unchanged
  document again when only the caret moves or you switch tabs, and a document is never validated twice at the same
  time. The FMA rules of PK-Meldewesen (validation and HTML check report) run one after the other. With a 150 MB
  QMV report each of these runs needs about 4 GB, so several of them in parallel could exhaust the memory and freeze
  the computer.
- **Example identifiers are not looked up online.** **Check Identifiers Online**, the online stage of a validation,
  the hover and `fxt-cli` skip the synthetic `XMPL` LEIs and ISINs of the FundsXML sample files instead of reporting
  each one as "not registered at GLEIF" or "not in ESMA FIRDS"; the result says how many were skipped. See
  [Online Identifier Lookup](../industry/identifier-lookup.md#check-every-identifier-of-a-document).
- **Wrong LEI check digits in the online check.** In XML, **Check Identifiers Online** now also reports a value with
  wrong check digits in an LEI element (`<LEI>`, `IssuerLEI`, …) as an error. Before, such a value was not recognised
  as an LEI and silently skipped. See [Online Identifier Lookup](../industry/identifier-lookup.md#check-every-identifier-of-a-document).
- **Only real FundsXML examples.** The FundsXML download keeps FundsXML documents, XSLT stylesheets, Schematron
  files and XPath/XQuery snippets; Maven `pom.xml` files and other code of the examples repository no longer show up
  as examples, and an existing cache is cleaned at startup. See [FundsXML Extensions](../industry/fundsxml.md).
- **Filter the Problems panel by severity.** Click the error or warning counter in the PROBLEMS header to list only
  errors or only warnings; click it again to list all problems.
- **Open the entry of an online finding.** Findings of **Check Identifiers Online** in the Problems panel link to the
  identifier's entry at GLEIF, in the ESMA FIRDS register or at OpenFIGI (row link and **Open at …** in the row menu).
  See [Online Identifier Lookup](../industry/identifier-lookup.md#check-every-identifier-of-a-document).

## 3.3.0 (2026-11-16)

**Online identifier lookup (GLEIF, ESMA FIRDS, OpenFIGI)**

- **Is the LEI registered, does the ISIN exist?** The identifier checker of the industry, FundsXML and PK-Meldewesen
  panels looks an LEI up at GLEIF (name, address, registration and entity status, next renewal) and an ISIN at ESMA
  FIRDS (name, CFI code, issuer LEI, EU trading) or, when FIRDS does not know it, at OpenFIGI. **Check Identifiers
  Online** (panels, Tools menu) checks every LEI and ISIN of a document and reports unknown, lapsed, retired or annulled
  LEIs, unknown or no longer traded ISINs and reported CFI codes and issuer LEIs that differ from ESMA FIRDS in the Problems panel. Optionally with every validation and as a hover in
  the editor (Settings → Network & Security, off by default); on the command line `fxt-cli lei`, `fxt-cli isin` and
  `fxt-cli validate --gleif --isin`. See [Online Identifier Lookup](../industry/identifier-lookup.md).

**External XSLT processors**

- **Run stylesheets on another XSLT processor** - Saxon PE/EE, xsltproc, Altova RaptorXML or a script: set them up in
  *Settings → XSLT Processors* (presets, parameter syntax, a Test run) and choose one in the Transform panel, in a
  scenario (`xsltProcessor`), for the XSLT stage of the PDF/FOP panel, in batch runs and on the command line
  (`fxt-cli transform --processor`, `fxt-cli fop --xslt-processor`). Unsaved editor text is handed over next to the
  file, so includes resolve; errors show their line as with Saxon HE. Debugging, profiling, XSpec and the live
  preview stay on Saxon HE. See [External XSLT Processors](../guides/transform-query/external-processors.md).

**YAML**

- **YAML editor:** `.yaml` / `.yml` files get syntax colours, folding by indentation and a syntax check while you
  type, with the error at its line and column.
- **JSON Schema for YAML:** validation and completion from the schema a YAML file declares
  (`# yaml-language-server: $schema=…` or `$schema:`), a project binding or **Set Schema…**; problems are underlined
  on their key. `fxt-cli validate` checks YAML files too.
- **Format** re-indents YAML (and leaves documents with comments or anchors alone), **JSONPath** queries run on
  YAML, **Generate Sample** writes YAML. Application tags such as CloudFormation's `!Ref` no longer stop a
  conversion. See [YAML](../guides/json-yaml.md#yaml).
- **Tree and Grid for YAML:** YAML documents get the JSON Tree and Grid views. Edits are written into the YAML text
  at their place, so comments, anchors, tags and formatting stay; a change that cannot be placed asks before the
  document is written again. See [Tree and Grid for YAML](../guides/json-yaml.md#tree-and-grid-for-yaml).
- **Schemas by file name:** a Schema Library mapping can name the JSON and YAML files it is for (`docker-compose*.yml`,
  `.github/workflows/*.yml`), and the optional [SchemaStore catalog](../guides/design-schemas/schema-library.md#4-schemastore) finds the schema of
  hundreds of known file types by their name - for files that declare no schema themselves.
- **Command line and MCP:** `fxt-cli validate` also uses the `$schema` of JSON files and the file-name patterns,
  `--schemastore` adds the SchemaStore catalog (`fxt-cli validate --schemastore .github/workflows`), and folders
  include YAML by default. `fxt-cli query` runs JSONPath on YAML files. The MCP tool `validate` checks JSON and YAML
  (new arguments `format`, `json_schema_path`). See [Command Line](../automate/cli-validate.md#validate).
- **Compare JSON and YAML by their data:** the Compare view's new **Data** mode and `fxt-cli compare` ignore member
  order, formatting, comments and anchors, compare a JSON file against a YAML file, match array items by key members
  and report JSONPath locations. **Compare Folders** and `fxt-cli compare` on two folders also compare JSON and YAML
  files by their data. See [YAML](../guides/json-yaml.md#yaml).
- **New YAML files** start with `---`; templates for a schema-bound YAML document, a Docker Compose file and a GitHub
  Actions workflow.

**Large files**

- **Edit large files:** the Large File Viewer's new **Graphic** tab shows a part of the file — an element, or a page
  of up to 1,000 children of a huge element — in the grid, where it can be edited with undo/redo. **Apply to File**
  writes only that part back into the file in one streaming pass (the rest stays byte for byte as it was, the
  original is untouched if writing fails; Settings can keep the previous version as `.bak`). See [Large File Viewer](../guides/edit-xml/large-files.md#graphic-view-and-edit-a-part-of-the-file-xml).
- **Jump anywhere:** **Go to** an XPath such as `/orders/order[1500000]` (Ctrl+L) or a child number, **Previous
  page…** in the tree, and **Show in Structure** from a text row or a search match.
- **Statistics:** one pass over the file lists every element path with counts, occurrences per parent, attributes
  and a sample value.
- **Export all records:** all children of an element — not only the loaded 1,000 — to CSV or Excel.
- The viewer notices when the file changes on disk and offers to reload it; character references such as `&#233;`
  are decoded in the tree and table.

**ESMA Reporting**

- **EMIR Refit trade reports** (auth.030): a new extension binds them to ESMA's schema (also in the BizData
  envelope) and checks ESMA's table of mandatory and not applicable fields per action type and level, the record
  count, UTI, LEI and ISIN; every element shows its EMIR field number. See [ESMA Reporting](../industry/esma-reporting.md).
- **SFTR reports** (auth.052) are checked the same way, per action type, level and type of SFT.
- **Conditional EMIR and SFTR fields:** ESMA's rules for the fields marked *C* - reported only when other fields
  say so, or never then - are checked too (174 rules for EMIR, 104 for SFTR; SFTR collateral per component).
- **Dates in EMIR and SFTR reports** are checked in the order ESMA requires - execution, valuation, confirmation,
  clearing, event, expiration, maturity and termination against each other and against the reporting timestamp.
- **MiFIR transaction reports** (auth.016) are checked with ESMA's content rules: venue and trading capacity, LEIs,
  ISINs, CONCAT codes, currencies and the instrument fields the CFI code requires or forbids.

**KAG-Meldewesen (FMA)**

- **AIFMD reporting:** a new extension for Austrian management companies binds the AIFM and AIF files to ESMA's
  schema v1.2 and checks them with the FMA's rules (reporting period, content blocks, conditional fields, percentages,
  rankings, LEI/ISIN) - each finding on its line, each element with its ESMA field number, guidance and FMA rule in the
  Inspector. See [KAG-Meldewesen](../industry/kag-meldewesen.md).
- **Money market fund reports** (ESMA auth.093) are validated in their BizData envelope and checked with ESMA's
  application rules (periods, share classes, liquidity profile, stress tests, assets, codes).
- **Industry extension panels:** **Check Active Document** validates like **F8** - the problems go to the PROBLEMS
  panel with a click to the line and are underlined in the text; the panel shows the counts. A switched-off
  extension that recognises an opened document is offered once in a bar above the editor, and the field labels of
  ESMA and KAG reports appear when the mouse rests on a tag name. See [Industry Extensions](../industry/index.md).
- **KAG-Meldewesen rules:** money market fund reports are checked with the content rules of ESMA's validation
  rules v07 (periods, LEIs, master/feeder, yields, stress tests, CFI code per asset type, credit assessments,
  investor shares, arrangements, monthly figures, LVNAV data) - 211 of the table's 254 rules, the rest need ESMA's
  registers. AIF files get the FMA rules on individual exposures, currency exposures and private equity fields.
  See [KAG-Meldewesen](../industry/kag-meldewesen.md#money-market-fund-report).
- **KAG-Meldewesen:** **Check Report (HTML)** with the findings by rule and, for DeRiMV, a table of every fund's
  use of its limits; **Import DeRiMV from CSV/Excel** (the risk management's CSV layout) and **Export to
  Excel/CSV**; grid formulas for DeRiMV reports and AIF files; options for the AIFMD sum tolerance and the DeRiMV
  limits; templates, analysis queries and schema favorites. See [KAG-Meldewesen](../industry/kag-meldewesen.md).
- **Derivative risk report (4. DeRiMV):** the UCITS report `Derivatemeldung` is bound to the FMA's schema and checked
  against the limits of the global exposure (commitment 100 %, absolute VaR 20 %, relative VaR 200 %), the fund's own
  limit, the period maximum and ISIN check digits. **New Derivative Risk Report (Example)** opens a fictitious report.

**PK-Meldewesen (FMA)**

- **New extension for Austrian pension fund reports:** the quarterly report (PK-QMV), the annual report (PK-FJMV)
  and the ECB report are recognised by their root element and bound to the shipped FMA taxonomy 2.9.0 Hotfix2 - also
  when the schema location in the file points to an unreachable network path. A status bar badge
  (**PK-QMV Q1/2026**) and a side panel show the report, its schema and the FMA documentation. See
  [PK-Meldewesen](../industry/pk-meldewesen.md).
- **FMA rules:** the 180 rules of the FMA validation workbook (plus optional additional plausibility checks) run
  on quarterly reports with **F8** and in `fxt-cli validate`; every finding names its FMA code, the VRG and the
  object and jumps to its line. **Rule Report (HTML)** shows a dashboard per VRG, all results and the rule catalogue;
  tolerances and look-through limits are set in the side panel.
- **FMA labels:** row, column and template codes show their FMA name, explanation and code-list values in the
  Inspector, as the grid tooltip and when hovering a code in the text. **Grid formulas and filters** for the quarterly
  report can be added to a copy and removed again before submission.
- **Prepare Submission:** cleans the report (no grid formulas, UTF-8), checks it against the schema and the FMA
  rules, proposes the next running number and writes the ZIP under the FMA's file name
  (`34.pfq.20190331.00001.test.zip`).
- **Newer taxonomies** are imported from the FMA's ZIP and chosen in the side panel (no restart); an example report,
  the schema documentation, six Query Console snippets, new-file templates and favorites come with the extension.

**Editing**

- **Spreadsheet Converter for everyone:** XML becomes a **table** – one row per record (every `<Order>`), one
  column per value – instead of only the XPath list. Edit it in Excel and convert it back; any other CSV file or
  sheet becomes XML too, one element per row. The dialog explains each choice, has tooltips and a **?** to the
  documentation, and previews the table or the XML before anything is written. With a CSV document open it
  starts with Spreadsheet → XML; a malformed document's message has **Go to Error**. See
  [XML Editor](../guides/convert.md#xmlexcelcsv-converter).
- **Validation results stay with their document:** after Validate / F8 or a run of the Validation panel,
  switching to another tab and back shows the result and the problems again (until the text changes). A run that
  finishes after you switched tabs goes to the document it checked.
- **Show problems:** the Validation panel's "N problems — show below the editor" now also shows the first problem in
  the editor, on every click.
- **Save confirmation:** after a save the status bar shows **Saved orders.xml (12:55:18)** for a few seconds, also
  when the file had no changes. See [Status Bar](workspace.md#status-bar).

**Fixes**

- **First start after installing on Windows:** the virus scanner checked every program file when the application
  first opened it, so the first start took 13 seconds or more. The installer now opens every file once as its last
  step, so this check happens during the installation.
- **Very large documents in the text editor:** resting the mouse on a document over 2 MB no longer freezes the
  application (the hover context is skipped there), and files from 256 KB are prepared off the UI thread when opened.

**Opening files**

- **XML in files with other extensions:** a file whose extension the app does not know (`web.config`, `.xaml`, `.gpx`,
  `.svg`, a file without extension, …) is opened by its content - as XML, HTML or JSON with all their features
  instead of plain text.

**JSON**

- **Format detection fixed:** a plain JSON file with a URL or a time such as `10:30` in a string was taken for
  JSON5 (and warned about lost comments in the grid); the flavor is now read from the tokens, not guessed by
  patterns. JSON5 strings with apostrophes, hex numbers and `.5` / `5.` numbers are read correctly.
- **Format** uses the JSON indentation from Settings; **Minify** keeps `null` members.
- Parse errors carry the column; JSONC and JSON5 files are validated against their JSON Schema (the
  violations point at the original lines).
- **Schema help while typing:** with a JSON Schema bound, Ctrl+Space (or typing `"` / `:`) proposes the missing
  properties - required ones first - and the allowed values; hovering shows the schema's description, type and
  limits, and the inspector has a **JSON Schema** section for the selected value. `$schema` is also found while the
  document is incomplete.
- **Problems in place:** validation problems are underlined in the text (with a gutter badge and the message on
  hover) and marked in the grid.
- **Format keeps comments:** formatting changes only whitespace - comments, quote style, JSON5 numbers and trailing
  commas stay.
- **Sort Keys** (top level or recursive) in the text editor's and the grid's context menu; comments move with their
  members.
- **Folding** of objects, arrays and block comments in the text editor; the context menu's Format / Minify /
  Validate entries work again.
- Ctrl+Z right after opening a file no longer empties the editor.
- **Quick fixes for schema violations:** add a missing required property, replace a value with an allowed one,
  remove a property the schema does not allow - one undo step, formatting kept.
- **Generate a sample JSON** from a JSON Schema (the open schema or the bound one), required properties only or
  all.
- **Grid:** JSONPath **filters**, validation markers, the **entry helpers** panel with the schema's properties and
  values, and pasting tab-separated cells into a table as one undo step.

## 3.2.0 (2026-11-13)

**Editing**

- **"Edited with FreeXmlToolkit" comment:** saved XML, XSD, XSLT, Schematron and XProc files carry a comment after
  the XML declaration with the version and the user from Settings → User Info, as other XML editors do. It is
  updated on every save, not repeated, and can be switched off (Settings → Editor → Mark saved XML files). See
  [Settings](settings.md).
- **Filter from a value:** in the Graphic view, **Filter…** on a simple cell or leaf row opens with a matching
  expression already filled in — `Country` = `AT` in a `Position` row gives `Position[Country='AT']`; Enter applies
  it. See [Grid](../guides/edit-xml/grid.md).

**Querying**

- **XPath results as a table:** the Query Console's **Table** button now works for XPath too, not only for XQuery —
  `/order/item` shows one row per item with its child elements as columns. See
  [Query Console](../guides/transform-query/query-console.md).

**Standards**

- **Older language versions (expert mode):** XPath 1.0 / 2.0 / 3.0, XSLT 1.0 / 2.0, XQuery 1.0 / 3.0, XSD 1.0 and
  XML 1.0 can be chosen, and the Schematron query binding of schemas without one. XPath 1.0 and XSLT 1.0 run on the
  JDK's real 1.0 processors; newer syntax, functions and instructions are reported as errors, so code written in
  FreeXmlToolkit runs on older processors too. Version pickers in the Query Console, XPath search, Transform and
  Validation panels, per project binding and scenario, `--lang-version` / `--xsd-version` / `--xml-version` /
  `--schematron-binding` on the command line and version arguments for the MCP tools. Off by default. See
  [Language Versions](standards-versions.md).

**AI**

- **Refine AI results step by step:** Ask AI in the Query Console refines the query already in the console, Generate
  stylesheet can revise the Transform panel's stylesheet (and apply the result to its tab as one edit), and the AI
  panel has a follow-up field for every action — explain, fix, query and stylesheet — that continues the
  conversation and sends your own edits of an inserted result along. See
  [AI Assistant → Follow-ups](../guides/ai-assistant.md#follow-ups).

**Appearance**

- **oXygen and XMLSpy-like syntax colours:** two more schemes that recreate the text-view colours of those
  editors, in a light and a dark variant. See [Settings](settings.md#syntax-colours).

**Fixes**

- **Undo after repeated edits:** two text edits or renames in a row on the same node are one undo step again —
  Ctrl+Z did nothing for them before.
- **Query Console `doc()`:** an XQuery on a saved document resolves relative `doc()` and `unparsed-text()` next to
  the document.
- **Folding large elements:** folding a large element in the text view — e.g. `<Funds>` of a FundsXML file with
  24,000 lines — froze the application. It now takes well under a second, and so do Collapse all and Expand all;
  the caret jumps over a folded block. The fold toggles in the gutter are chevrons in the theme colours; a folded
  block shows as a highlighted chip. Elements whose start tag spans several lines (attributes on their own lines,
  such as the FundsXML root) can be folded too; tags inside comments and CDATA no longer count.
- **Update check behind corporate networks:** when GitHub's API refuses (rate limit on a shared address), the check
  reads the release page instead. The downloaded update is then verified against the release's `SHA256SUMS.txt`
  instead of being installed without a checksum check.
- **Clearer messages:** Open from URL names the HTTP status; Copy View as Image copies the visible area when the
  whole view is too large for the clipboard; file associations blocked by an administrator policy say so; an
  unreachable remote schema is not fetched again on every open for ten minutes; stopping the debugger is no
  longer treated as a failure.
- **Grid tables after sorting:** sorting a table column no longer collapses the table, and the selected row stays
  selected.

## 3.1.0 (2026-11-11)

**AI**

- **MCP server for AI agents:** `fxt-cli mcp` lets Claude Code and other MCP clients validate documents, run and
  test XSLT/XQuery (with XSpec), explore schemas, outline large documents and compare results — read-only and
  sandboxed, restricted to the folders you name. Eleven tools; administrators can switch it off with
  `ai.mcp.allowed=false`. See [MCP Server](../automate/mcp-server.md).
- **AI assistant** (off by default): fix or explain a validation problem, turn a question into XPath / XQuery, and
  generate a stylesheet from a target sample — with a model on your computer (Ollama, LM Studio) or a provider you
  choose (OpenAI-compatible, Anthropic). Every answer is checked by the application (compiled, run, validated) and
  repaired up to three times before you see it; nothing is applied without you. Data levels and a request preview
  control what leaves your computer. See [AI Assistant](../guides/ai-assistant.md).

**Appearance**

- **System theme and accent colour:** Settings → Appearance → Theme offers **System**, which follows the light or
  dark setting of your operating system while the application runs. The **accent colour** (eight presets or your
  own) colours buttons, selection, focus and links, with readable contrast kept automatically. See
  [Settings](settings.md#accent-colour).
- **Editor font:** font, size and line spacing of every code editor, and a zoom (Ctrl+mouse wheel) that can apply
  to all editors and be remembered. The grid uses the editor font too. See [Settings](settings.md#editor-font).
- **Text size, font and density of the interface:** Small to Extra Large text, your own interface font, and a
  Compact, Normal or Comfortable density. See [Settings](settings.md#text-size-and-font).
- **Syntax colours:** colour schemes for XML, JSON and XPath (Monokai and others, each with a light and a dark
  variant) and your own colour per role. See [Settings](settings.md#syntax-colours).
- **High contrast:** stronger texts, borders and focus rings on top of the light or the dark theme. See
  [Settings](settings.md#high-contrast).

**Editing and output**

- **Export views:** the XSD diagram, the XML / JSON grid and the profiler's flame graph can be saved as PNG, SVG or
  PDF, or copied to the clipboard as an image (File → Export View…, Edit → Copy View as Image, context menu). See
  [Exporting a Graphical View](../get-started/workspace-tour.md#export-view).
- **Switching views keeps your place:** going from Text to Tree, Graphic or Overview selects the node at the caret;
  going back to Text puts the caret on the node you had selected and tints its lines. See
  [View Modes](../get-started/workspace-tour.md#view-modes).
- **Transform from open tabs:** STYLESHEET → Change and INPUT → Change list every open XSLT / XML tab, saved
  or not, and a **Use current tab** button takes the tab you are editing — a generated stylesheet opened in a new
  tab runs straight away, with its editor text. See
  [Transform Panel](transform-panel.md#stylesheet).
- **External XSL-FO processors:** render PDFs with Antenna House Formatter, RenderX XEP, another Apache FOP or a
  script of your own; the XSLT stage, the intermediate FO and the debugger stay the same. Set them up under
  Settings → Extensions → XSL-FO Processors, choose one in the PDF/FOP panel, in a PDF scenario or with
  `fxt-cli fop --processor`. See [PDF Generator](../guides/publish-pdf.md#external-xsl-fo-processors).
- **One look for every Excel export:** validation problems, the Schema Analysis report, the Data Dictionary and the
  XML → Excel conversion share one house style — dark header, striped rows, no gridlines, an info sheet, frozen
  header and auto-filter, printed one page wide. See [XSD Validation](../guides/validate/xsd.md).

**Plugins and FundsXML**

- **A page per industry plugin:** ISO 20022, ebInterface, FinDatEx and XBRL each have their own guide; the
  [Industry Plugins](../industry/index.md) page compares them.
- **Recognised documents are marked:** while the FundsXML extension is on, a FundsXML document shows a
  **FundsXML** mark in the status bar; a click opens the FundsXML panel. Plugins can add such marks too. See
  [FundsXML Extensions](../industry/fundsxml.md#recognised-documents-the-fundsxml-mark) and
  [Writing Plugins](../extend/writing-plugins.md#document-badges).
- **FundsXML data-quality checks** compare position weights, net asset values and portfolio dates with the fund,
  subfund, segment or share class the portfolio belongs to, so share-class portfolios no longer add up to 300 %.
  Positions in country-specific data are no longer taken for portfolio positions, and assets used only by an
  earning no longer count as unused. See
  [FundsXML Extensions](../industry/fundsxml.md#data-quality-checks).

**Documentation**

- **Supported standards:** one table lists the XML-related standards and versions FreeXmlToolkit reads, validates,
  runs or writes, and the engine behind each. See [Supported Standards](../get-started/features.md#supported-standards).

## 3.0.0 (2026-11-09)

**Platform and enterprise**

- **German user interface:** Settings → Appearance → Language (System default, English, Deutsch);
  all layouts and the shell's messages are translated. See [Settings](settings.md).
- **Command line `fxt-cli`:** validate (XSD, DTD, RELAX NG, Schematron, JSON Schema; text, JSON,
  JUnit and SARIF reports), transform (XSLT, XQuery, XProc, with profiling), xsd-doc, xspec,
  scenario, compare, merge, convert, fop. See [Command Line](../automate/command-line.md).
- **Administrator policies:** machine-wide `policy.properties` (locked) and `defaults.properties`,
  telemetry and updates can be switched off centrally, silent installation. See
  [Administration](../administer/policies.md).
- **Plugins:** an API for activities with side panels, menu items, validators, startup tasks,
  document listeners, stylesheets and schemas; jars in `~/.freeXmlToolkit/plugins`, managed in
  Settings → Extensions → PLUGINS. FundsXML is now a plugin. See [Plugins](../industry/manage-extensions.md) and
  [Writing Plugins](../extend/writing-plugins.md).
- **Industry plugins** (off by default): ISO 20022 payments / SEPA, ebInterface, FinDatEx EMT/EET/EPT/TPT (V7 and V8),
  XBRL with Arelle. See [Industry Plugins](../industry/index.md).
- **Projects and transformation scenarios:** `.fxtproj` files bind a schema (XSD, DTD, RELAX NG,
  JSON Schema), a Schematron and a transformation scenario to files by pattern, add catalogs and
  store named scenarios (XSLT, XQuery, XProc, PDF through FOP).
  - **Project Settings** edits all of it without touching the JSON.
  - **Validate Project** checks every bound file.
  - Scenarios run for the chosen files (`${file}`, `${name}`), from the Explorer and with
    `fxt-cli scenario --input`.
  - Recent projects are on the menu and the Welcome page.
  - The project reloads when its file changes.

  See [Projects](../guides/projects.md).
- **Accessibility:** screen-reader names for every button and field, WCAG AA contrast in both
  themes, documented keyboard alternatives. See [Accessibility](accessibility.md).
- **Security:** no external entities in Schematron validation, HTML previews without JavaScript or
  remote content, XProc pipelines run no programs and reach no network, schemas are never fetched
  from internal addresses, Saxon's parser hardened, SBOM with every release. DTDs and RELAX NG
  schemas cannot send local files to a server (a parse never mixes local files and downloads), the
  output of project scenarios stays inside the project folder, YAML alias bombs are stopped, and
  Jackson, jsoup and AssertJ are past their known vulnerabilities. See [Threat Model](../administer/threat-model.md).

**XML work**

- **DTD and RELAX NG** (XML and compact syntax): validation against the declared or a bound
  grammar, with IntelliSense. See [Schema Support](schema-support.md#dtd-and-relax-ng).
- **Compare and merge:** XML compared by structure (namespaces, attribute order, whitespace,
  element order), folder comparison, three-way merge. 
- **Conversion:** XML ↔ JSON ↔ YAML (Tools menu, `fxt-cli convert`).
- **Large File Viewer:** files of any size (1 GB in seconds, a few MB of memory) with search,
  structure tree, record table and streaming validation. See [Large Files](../guides/edit-xml/large-files.md).
- **XSLT profiler:** hot spots, call tree, flame graph and line times (Transform panel → Profile run).
- **XSpec:** run XSpec tests for XSLT, XQuery and Schematron, with HTML and JUnit reports.
- **FundsXML:** 17 data-quality checks with a report and as Query Console snippets, analysis queries,
  and grid formulas and filters for funds, positions, master data and transactions. See
  [FundsXML Extensions](../industry/fundsxml.md#data-quality-checks).
- **Grid:** filters inside opened table cells, saved filters (off when opened), formulas first under
  their element, German number format; much faster with very large tables (680,000 records).

**Signatures and encryption**

- **XML Encryption 1.1:** the Signature page is now **Sign & Encrypt** with **Encrypt**, **Decrypt**
  and **Inspect**. Encrypt the whole document, the element at the caret or an XPath selection for
  any number of recipients (certificate, keystore entry, shared key file, password); decrypt with
  your private key, a shared key or the password. The XML editor's context menu offers **Encrypt
  Element… / Decrypt…**. See [XML Encryption](../guides/sign-encrypt/encryption.md).
- **Signature algorithms:** RSA, RSA-PSS and ECDSA, a selectable digest and canonicalization;
  new certificates with RSA or EC keys. See [Digital Signatures](../guides/sign-encrypt/signatures.md).
- **`fxt-cli sign`, `verify`, `encrypt`, `decrypt`** (also `--inspect`). See
  [Command Line](../automate/cli-sign.md#sign).

**More**

- **`fxt-cli query`** runs XPath, XQuery and JSONPath; the **XQuery profiler** shows where a query
  spends its time (Run ▾ → Profile Query, `fxt-cli transform --profile`).
- **Regression checks for scenarios:** compare a scenario's output with an expected result
  (Check, Differences, Accept; `fxt-cli scenario --check`). See [Projects](../guides/projects.md).
- **XML compare:** ignore XPaths, XMLUnit placeholders and a numeric tolerance.
- **XSpec templates** in File → New.
- **Problems, Query Console hits and FundsXML data-quality findings** open in the document's
  current view (Tree or Graphic) instead of switching to the Text view.
- **Grid:** a click elsewhere keeps the value you are editing (like Enter) and closes an open
  context menu; the XSD diagram's context menu closes the same way.
- **One look for every dialog**, light and dark; banner and dialog images in the Windows installers.
