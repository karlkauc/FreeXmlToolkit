---
description: "What the next FreeXmlToolkit release brings, with links to the release notes of every version."
---

# What's New

The highlights of each release. The complete notes and all downloads are on the
[GitHub Releases page](https://github.com/karlkauc/FreeXmlToolkit/releases); the version you are
running is shown under **Help → About FreeXmlToolkit**.

Below: what the next release brings. The released versions are on [What's new in 3.x](whats-new-3.md)
(current release 3.11.0) and [2.x](whats-new-2.md).

## Unreleased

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

## Released versions

- [3.x](whats-new-3.md) - 3.0 to 3.11.0, the current release
- [2.x](whats-new-2.md)
