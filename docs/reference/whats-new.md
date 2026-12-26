---
description: "What the next FreeXmlToolkit release brings, with links to the release notes of every version."
---

# What's New

The highlights of each release. The complete notes and all downloads are on the
[GitHub Releases page](https://github.com/karlkauc/FreeXmlToolkit/releases); the version you are
running is shown under **Help → About FreeXmlToolkit**.

Below: what the next release brings. The released versions are on [What's new in 3.x](whats-new-3.md)
(current release 3.12.0) and [2.x](whats-new-2.md).

## Unreleased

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

## Released versions

- [3.x](whats-new-3.md) - 3.0 to 3.12.0, the current release
- [2.x](whats-new-2.md)
