---
description: "What the next FreeXmlToolkit release brings, with links to the release notes of every version."
---

# What's New

The highlights of each release. The complete notes and all downloads are on the
[GitHub Releases page](https://github.com/karlkauc/FreeXmlToolkit/releases); the version you are
running is shown under **Help → About FreeXmlToolkit**.

Below: what the next release brings. The released versions are on [What's new in 3.x](whats-new-3.md)
(current release 3.13.0) and [2.x](whats-new-2.md).

## Unreleased

- **XSLT stylesheets as blocks**: the **Graphic** view shows loops, conditions, values and output elements as rows that you
  edit, insert, move and delete. Beside each row stands what it gives with your XML document, and paths that find nothing are
  marked. The structure of the input stands on the left: drag an element onto the stylesheet and choose whether it becomes a
  loop, a template, groups or a count. Your formatting stays as it is. **Blocks | Grid** switches back to the grid.
  [More](../guides/transform-query/xslt-blocks.md)
- **Expressions without XPath**: **Edit Expression…** in the menu of a block opens a builder that puts a value together from steps, such as
  a number format or a text behind it, and a condition from rows of field, comparison and value. Every step shows what it
  gives with your XML document. [More](../guides/transform-query/xslt-blocks.md#build-an-expression)
- **Choosing a schema that cannot be loaded** now says why: a message names the schema and, for XML, the line and
  column where it is not well-formed. Before, only the status bar showed an error.
- **Schemas whose components contain each other** (UBL invoices, SIRI, KML) now offer auto-completion, entry helpers and
  schema information in the Properties panel, and take little memory: UBL 2.1 loads in a few seconds and about 30 MB,
  before it filled the memory for minutes and was then bound without these helpers. Other large schemas need less memory
  too. Elements that may contain themselves are suggested at every depth.
- **Schemas that declare their elements only in included files** (JATS) offer their elements in the editor; before, the
  suggestions stayed empty.
- **Sample XML with Options** works with schemas whose components contain each other. The table lists the paths closest to
  the root, deeper ones can be typed in. A rule inside nested choices now always selects its branch; before, chance decided.
- **Documentation of schemas whose components contain each other** (UBL, SIRI, KML) no longer runs out of memory: each
  declaration gets one page that lists where it is used. This happens by itself when a schema has too many paths; the new
  option **Elements** (`fxt-cli xsd-doc --elements`) selects it for any schema. It applies to HTML, PDF, Word and the
  Excel data dictionary.
- **HTML documentation** covers global elements declared in included files (a schema with nothing else, such as JATS, had
  no start page), and types without a page of their own are no
  longer shown as links that lead nowhere.
- **Documentation shows how often a referenced element occurs**: for elements and attributes included by `ref`, the HTML
  pages, the overview diagram and the Excel data dictionary show the bounds of the reference. Before, they showed those of
  the global declaration, usually `1`.
- **Word documentation** draws its diagrams without drop shadows: the file is smaller and finished sooner.
- **Large files with Windows line breaks** no longer freeze the window for a moment right after opening.
- **The FundsXML data quality report** and the HTML pages of the shipped example stylesheets and queries name their
  language. Before, the check of the opened report marked the page for a missing `lang` attribute.
- **Looking up many ISINs online** no longer gives up when the ESMA register is too slow for a full request (HTTP 504,
  for example with 100 widely traded shares): the lookup goes on with fewer ISINs per request.
- **XSLT Workbench** with a file chosen on opening, or reopened at the next start: it now waits until the files are read.
  Before, it briefly reported a well-formed file as not well-formed and could miss the stylesheet's parameters.
- **Number fields** (such as Min and Max occurs in the Properties panel, and those in Settings) keep their value when
  they are emptied or hold letters. Before, emptying one could cause an internal error, and the field stayed empty.
  This also holds for the time fields of the grid, where an emptied hour became `00`, and for facet values.
- **Excel export** no longer fails on computers where Java cannot measure fonts. Before, the first export of a session
  stopped without a message, and the spreadsheet converter did nothing until the next start of the application.
- **Properties panel**: Use, Form, Process contents and the schema's form defaults are picked from their two or three
  valid values and no longer take free text. An invalid Use or Form from a file stays until you
  pick another value.
- **Schematron rule with AI** (Validation panel) writes a rule from a description such as "the weights add up to 100 %". The
  rule is checked: it has to accept a correct document and report a wrong one. It goes into a new Schematron or into
  one that is open.
- **Fix group with AI** corrects many problems of the same kind with one change, for example all decimal commas: group the
  Problems list by rule and right-click the group. The whole changed document is validated, every place is listed with its
  value before and after, and applying is one undo step.
- **Fix with AI** corrects errors in **XSLT stylesheets** and **Schematrons** and checks the result with the check that
  reported the error: the stylesheet and the Schematron must compile. Removing the element or writing `true()` does not
  count as a fix. The data level must allow *Excerpts*.
- **Fix with AI** says **Verified** only when the check really ran. Before, a fix was also marked as verified when the
  validation could not run, when the Schematron was in another folder, or for messages in XSLT, Schematron and
  XProc documents that the validation never reports. Such a fix is now marked **Not checked**, with the reason; a
  Schematron in another folder is read.
- **Fix with AI** accepts a correct fix when the same message stands on several lines, or when the document has more than
  200 problems. Before, such fixes were rejected and up to three repair rounds ran for nothing. In turn, a fix that adds
  another occurrence of a known error is now rejected.
- **AI assistant, level "Schema only"**: queries and stylesheets no longer send the outline of the document (element
  paths, counts, size) but the element paths of its schema. Without a schema nothing is sent, and the AI panel says why.
  This is the default for remote providers; to send the outline as before, allow **Structure** under **Settings → AI**. At
  every level the location of the schema is now cut to its file name.
- **AI answers cut at the length limit** end the run at once, and the AI panel names the limit and the setting **Answer
  length (tokens)**. Before, the model was asked three more times and cut again each time.
- **Fix with AI** is no longer offered for JSON, YAML, CSV, HTML, Markdown and XQuery documents, where it could not work.
  **Explain with AI** stays.
- **AI excerpts of XML on a single line** are now a part of the line around the problem, at most 6,000 characters. Before, the
  whole document was sent, or no excerpt at all when it was large.
- **AI help with Schematron findings**: the rule that reported the problem is sent along as written in its file (context,
  test, message). Before, the model saw only the test expression and the reported text. No value of your document is in it.
- **AI answers in your language**: explanations come in the language of the user interface.
- **AI help with FundsXML** uses the installed FundsXML knowledge pack: a question in German also finds elements with
  English names, and a problem is sent with the meaning of its element. This needs the FundsXML extension.
- **Scan languages** on the Documentation page only reads the schema files and also works with such schemas.
- **The example stylesheet `FundsXML_TechnicalReport.xsl`** is well-formed again and creates its PDF.
- **Closing the application on Linux** after an HTML preview can no longer end in a crash report of the system.
  Nothing was lost by it: settings and the session were saved before.

## Released versions

- [3.x](whats-new-3.md) - 3.0 to 3.13.0, the current release
- [2.x](whats-new-2.md)
