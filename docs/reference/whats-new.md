---
description: "What the next FreeXmlToolkit release brings, with links to the release notes of every version."
---

# What's New

The highlights of each release. The complete notes and all downloads are on the
[GitHub Releases page](https://github.com/karlkauc/FreeXmlToolkit/releases); the version you are
running is shown under **Help → About FreeXmlToolkit**.

Below: what the next release brings. The released versions are on [What's new in 3.x](whats-new-3.md)
(current release 3.9.0) and [2.x](whats-new-2.md).

## Unreleased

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

## Released versions

- [3.x](whats-new-3.md) - 3.0 to 3.9.0, the current release
- [2.x](whats-new-2.md)
