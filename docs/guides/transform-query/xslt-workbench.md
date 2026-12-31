---
description: "Develop an XSLT stylesheet with the input XML, the stylesheet and the live result side by side in the XSLT Workbench."
---

# XSLT Workbench

The XSLT Workbench puts everything you need to develop a stylesheet on one screen. Type in the
XML or in the stylesheet, and the result updates by itself.

![The XSLT Workbench: input XML on the left, the stylesheet in the middle, the live result on the right](../../img/unified-shell-xslt-workbench.png)

The screen has three zones side by side:

| Zone | Shows |
|------|-------|
| Left | The input XML document |
| Middle | The XSLT stylesheet |
| Right | The live result: the **OUTPUT** panel with its **Preview**, **Text** and **Table** views |

The Workbench uses the [split editor](../../get-started/workspace-tour.md#split-editor) for the
two documents and shows the OUTPUT panel beside them.

## Before you start

- An XML input document and an XSLT stylesheet. They can be open already, but do not have to be.

## Open the Workbench

Use any of these:

- Click **XSLT Workbench…** under **Options & Tools** in the **Transform** panel.
- Choose **Tools → XSLT Workbench**.
- Right-click an XSLT tab or an XML tab and choose **Open in XSLT Workbench**.

The Workbench takes the other document from the Transform panel's chosen stylesheet or input.
If the panel has none, a dialog asks you to pick one of your open documents, or **Open a
file…**.

## Develop a stylesheet

1. Open the Workbench as described above.
2. Edit the stylesheet in the middle zone or the XML in the left zone.
3. About 0.6 seconds after your last change, the transformation runs again and the right zone
   shows the new result.
4. Switch between **Preview**, **Text** and **Table** in the right zone to read the result.

The live preview always uses the bundled Saxon HE. Parameters and the output method come from
the [Transform panel](../../reference/transform-panel.md).

## The result zone

The header of the right zone shows:

| Element | What it does |
|---------|--------------|
| **input → stylesheet** | The names of the two files in use |
| **Live** toggle | Turns the automatic re-run on or off. It is the same switch as the Transform panel's **Live preview** checkbox |
| **Close Workbench** | Closes the Workbench |

## Close the Workbench

Click **Close Workbench**, click the **✕** of the OUTPUT panel, or close either of the two
documents. FreeXmlToolkit restores your previous editor layout, puts the OUTPUT panel back below
the editor and restores your earlier **Live preview** setting.

The next time you start the application, the Workbench opens again with the same two files, as
long as both still exist.

## Tips

- **Switch Live off** for large inputs, then run with **Run Transform** when you are ready.
- Set **parameters** and the **output method** in the Transform panel; the Workbench uses them.
- Switch the stylesheet to **Graphic** to edit it [as blocks](xslt-blocks.md), with the values each block gives.
- To step through the stylesheet, use **Debug** - see the [Debugger](debug.md).

## Troubleshooting

| Problem | Solution |
|---------|----------|
| The result does not change | Check that **Live** is on in the result zone's header |
| A red error shows instead of a result | Read the error in the OUTPUT panel header; the result returns once the stylesheet or XML is valid again |
| Everything is slow | Switch **Live** off and run manually |
| The Workbench did not reopen at start | One of its two files no longer exists; open it again with **XSLT Workbench…** in the Transform panel |

## Next steps

- [XSLT Blocks](xslt-blocks.md)
- [Run a transformation](run-xslt.md)
- [Debugger](debug.md)
- [Transform panel reference](../../reference/transform-panel.md)
