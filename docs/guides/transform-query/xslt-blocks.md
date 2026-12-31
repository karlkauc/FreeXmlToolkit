---
description: "Read and edit an XSLT stylesheet as blocks: loops, conditions and values as rows, with example values from your XML document."
---

# XSLT Blocks

The **Graphic** view shows an XSLT stylesheet as blocks. Each loop, condition, value and output element is one row, and
next to it you see what it gives with your XML document. You can edit, move and insert blocks without typing XSLT.

![A stylesheet as blocks, with the outline and the input on the left and example values on the right](../../img/unified-shell-xslt-blocks.png)

The blocks and the text are the same document. An edit in the blocks changes only the characters it concerns: your
formatting, comments and everything else stay as they are, and one **Undo** takes one edit back.

## Open the blocks

1. Open the stylesheet (`.xsl` or `.xslt`).
2. Click **Graphic** in the view switch.
3. For example values, open an XML document too, or choose an input in the **Transform** panel.

With **Blocks | Grid** at the top left you switch to the [grid](../edit-xml/grid.md), which shows every element and attribute of the
stylesheet. The application remembers your choice.

## Find your way

| Part | What it does |
|------|--------------|
| **Template selector** | Shows one template, or **Stylesheet** for all declarations |
| **Outline** (left) | Headings from the comments in the stylesheet. Click one to go there |
| **Input** (left) | The structure of your XML document, see [Use the input](#use-the-input) |
| **Line above the rows** | The blocks around the first visible row. Click one to go there |
| **Rows** | The blocks. Click the arrow, or press **→** and **←**, to unfold and fold a row |

The button at the top right hides the left column.

## See example values

The right edge of a row shows what the block gives with your input:

| You see | Meaning |
|---------|---------|
| A value | The result of the expression in the current pass |
| **5×** | How often a loop runs |
| **applies** | The condition is true in the current pass |
| **no match** | The path finds nothing in any pass. Often a typing error |
| **1 of 2 empty** | The value is missing in some passes |

Inside a loop, use the arrows at the top to go from pass to pass. The Properties panel lists all passes of the selected
block.

The values update shortly after each change of the stylesheet, the input or the parameters. The application runs a copy
of your stylesheet for this: it writes no file and does not touch the OUTPUT panel. A run stops after 5 seconds and then shows
what it has found so far. Switch the values off with the **123** button.

## Edit blocks

- **Change a value**: double-click an expression or text, or select the row and press **Enter**. **Tab** goes to the next value,
  **Escape** leaves the field unchanged.
- **Insert a block**: click a button in the bar above the rows to insert behind the selection, or drag the button to its place.
- **Move blocks**: drag the selected rows, or use **Alt+↑** and **Alt+↓**.
- **More**: right-click a row to wrap it in a loop or condition, duplicate it or delete it.

A place that XSLT does not allow is refused, and the line below the rows says why.

## Use the input

The **Input** section lists every element and attribute of your XML document once, with its count or first value. A dot
marks what the stylesheet uses. Type in the search field to find an element.

Drag an element onto the rows, or select it and press **Enter** to insert it behind the selected block. Then choose what
it becomes:

| Choice | Result |
|--------|--------|
| **Value** | The content of the element |
| **Loop** | One row per element. In a table this is a table row |
| **Own template** | A template for the element, and the call for it |
| **Groups** | One row per different value, with its count |
| **Only the count** | How many there are |

Below the choices, tick the values that become columns. The path is written relative to the place where you drop the
element. A single value dropped on a block is inserted without asking.

## Limits

- Stylesheets above 2 MB open in the grid.
- Inputs above 20 million characters give no example values and no input structure.
- While the stylesheet is not well-formed, the last blocks stay visible in grey and cannot be edited.
- Inside a function there is no current element, so nothing can be dragged there from the input.

## Next steps

- [XSLT Workbench](xslt-workbench.md) - input, stylesheet and live result side by side
- [Run a transformation](run-xslt.md)
- [Debugger](debug.md)
