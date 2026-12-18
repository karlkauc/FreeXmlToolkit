---
description: "What the next FreeXmlToolkit release brings, with links to the release notes of every version."
---

# What's New

The highlights of each release. The complete notes and all downloads are on the
[GitHub Releases page](https://github.com/karlkauc/FreeXmlToolkit/releases); the version you are
running is shown under **Help → About FreeXmlToolkit**.

Below: what the next release brings. The released versions are on [What's new in 3.x](whats-new-3.md)
(current release 3.10.0) and [2.x](whats-new-2.md).

## Unreleased

- **Faster start, and a picture at once.** The packages bring a startup cache: Java classes come pre-loaded, so the
  window appears in about half the time (Linux: 3.6 s → 1.9 s). On Windows and Linux the start picture is shown
  the moment you double-click, before the program files are read, instead of after several seconds of nothing on a
  computer whose virus scanner checks them. See [FAQ: The application takes long to start](faq.md#the-application-takes-long-to-start).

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

## Released versions

- [3.x](whats-new-3.md) - 3.0 to 3.10.0, the current release
- [2.x](whats-new-2.md)
