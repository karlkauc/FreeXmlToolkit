# Keyboard Shortcuts

All keyboard shortcuts in one place. The same list is available in the application
under **Help → Keyboard Shortcuts**, and every menu item shows its shortcut next to it.

!!! tip "macOS"
    On macOS use **Cmd** instead of **Ctrl** for the shortcuts below (see
    [Menu Bar → macOS](workspace.md#macos)). Because **Cmd+H** hides the application,
    Find and Replace is **Alt+Cmd+F**; full screen is **Ctrl+Cmd+F** (F11 works too).

## Files and Tabs

| Shortcut | Action |
|----------|--------|
| Ctrl+N | New file (opens the guided New File dialog) |
| Ctrl+O | Open file |
| Ctrl+S | Save current tab |
| Ctrl+Shift+S | Save As (the Save ▾ menu also offers Save All) |
| Ctrl+W (Windows/Linux also Ctrl+F4) | Close the active tab (asks to save unsaved changes) |
| Ctrl+Tab / Ctrl+Shift+Tab | Next / previous tab |
| Ctrl+, | Open the Settings page |
| Ctrl+Q | Quit FreeXmlToolkit (**Cmd+Q** on macOS; Alt+F4 on Windows works as usual). With unsaved documents one dialog lists them and offers **Save All** / **Don't Save** / **Cancel** - the same when the window is closed |

## Editor Groups

See [Split Editor](../get-started/workspace-tour.md#split-editor). Ctrl+1 ... Ctrl+9 stay the numbered bookmarks.

| Shortcut | Action |
|----------|--------|
| Ctrl+\ | Split the editor to the right (moves the active tab into the new group) |
| Ctrl+Shift+\ | Split the editor down |
| Ctrl+Alt+Left / Right | Focus the previous / next editor group |
| Ctrl+Alt+Shift+Left / Right | Move the active tab to the previous / next editor group |

## Editing and Search

| Shortcut | Action |
|----------|--------|
| Ctrl+Z / Ctrl+Y (or Ctrl+Shift+Z) | Undo / Redo (works from the Text, Tree and Graphic views) |
| Ctrl+F | Find (in the active document, in every view mode - see below) |
| Ctrl+H | Find and Replace (in the active document); **Alt+Cmd+F** on macOS |
| Ctrl+Shift+F | **Find in Files** - opens the [Search panel](../guides/edit-xml/search-in-files.md), prefilled with the editor selection |
| Ctrl+Shift+H | **Replace in Files** - opens the Search panel with the replace row expanded |
| Shift+Alt+F | Format (pretty-print) the active document |
| Ctrl+Space | Auto-completion ([IntelliSense](../guides/edit-xml/auto-completion.md)); also in the Query Console |
| Ctrl+T | Insert Template… (needs an open document) |
| Alt+Enter / Ctrl+. | Quick Fix - apply a [Schematron Quick Fix](../guides/validate/schematron-quick-fixes.md) on the caret line |
| Ctrl+D | Add the active document to favorites |
| Ctrl+F2 | Toggle the [bookmark](../guides/edit-xml/bookmarks.md) on the caret line |
| Ctrl+Shift+F2 | Name the bookmark on the caret line |
| F2 / Shift+F2 | Next / previous bookmark (in the text editor; continues in the next file) |
| Ctrl+1 … Ctrl+9 | Jump to quick bookmark 1 … 9 |
| Ctrl+Shift+1 … Ctrl+Shift+9 | Set / remove quick bookmark 1 … 9 on the caret line |

!!! warning "Changed shortcut"
    **Ctrl+Shift+F no longer formats the document.** Following the VS Code convention, it
    now opens **Search (Find in Files)**, and **Ctrl+Shift+H** opens **Replace in Files**.
    **Format Document moved to Shift+Alt+F** - the toolbar's **Format** button works
    unchanged. The in-editor find/replace stays on **Ctrl+F / Ctrl+H**.

## View

| Shortcut | Action |
|----------|--------|
| Ctrl+L | Show/hide the left side panel |
| Ctrl+Shift+P | Show/hide the [Properties inspector](inspector.md) |
| Ctrl+Shift+D | Show the Favorites panel (press again to collapse the side panel) |
| Ctrl+Shift+X | Toggle the [Query Console](../guides/transform-query/query-console.md) (XPath/XQuery/JSONPath) |
| Ctrl+K | Open the Query Console and focus its input (same as the header search pill) |
| Ctrl++ / Ctrl+- | Zoom in / out (Text view: font size; Graphic view: the grid in 10 % steps, 50-300 %) |
| Ctrl+0 | Reset the zoom to 100 % (Text view: font size, Graphic view: the grid) |
| Ctrl+mouse wheel | Zoom (Text view: font size, Graphic view: the whole grid) |
| F11 | Toggle full screen (also **Ctrl+Cmd+F** on macOS) |
| F1 | Show the Help menu (as a popup, like the header's **?** button) |

## Run, Validate and Convert

| Shortcut | Action |
|----------|--------|
| F5 | Run the active XQuery / XPath / XSLT / XProc document (does nothing for other documents - use F8 to validate) |
| Ctrl+Enter | Run the active XPath/XQuery, XSLT or XProc document (Run Query / Run Transform / Run Pipeline); in the Query Console: run the query |
| F8 | Validate the active document (same run as Tools → Validate, the toolbar's **Validate** button and the Validation panel's **Run Validation**) |
| Ctrl+E | Spreadsheet Converter… (Excel / CSV ↔ XML) |

## Debugger

See the [Debugger](../guides/transform-query/debug.md) page for details.

| Shortcut | Action |
|----------|--------|
| Shift+F5 | **Debug** - the active XSLT, XQuery or Schematron document, the PDF / FOP panel's stylesheet, or the Transform panel's (asks for one if none is set) |
| Ctrl+Shift+F5 | Re-run the last debug run (input read again) |
| F9 | Toggle the breakpoint on the caret line of a saved stylesheet (also **Tools → Toggle Breakpoint**) |
| Ctrl+F10 | Run to Cursor (starts the debugger to the caret line when none runs) |
| F5 / F7 / F8 / Shift+F8 | While the debugger is **paused**: Continue / Step Into / Step Over / Step Out (F5 and F8 keep their normal meaning otherwise) |
| Shift+F7 | While paused: Smart Step Into - choose which call on the line to step into |
| F6 | While the debugger runs: Pause (break at the next instruction) |
| Alt+F8 | While paused: Evaluate an XPath expression in the selected frame |

## Grid View (Graphic)

These work on the selected row of the [Grid View](../guides/edit-xml/grid.md) of XML and JSON documents.

| Shortcut | Action |
|----------|--------|
| Arrow keys, Home / End | Move the selection; Home / End jump to the first / last row |
| F2 | Rename the selected node / key |
| Delete | Delete the selected node(s) |
| Ctrl+C / Ctrl+X / Ctrl+V | Copy / Cut / Paste as sibling (in a table: copy as tab-separated text, paste fills cells) |
| Ctrl+Shift+V | Paste as child |
| Ctrl+D | Duplicate |
| Alt+Up / Alt+Down | Move the node up / down |
| Ctrl+A | Select the whole table (inside a repeating-elements table) |
| Ctrl+Shift+L | Show the table's filter row and open the filter cell of the selected column / hide the row ([filter row](../guides/edit-xml/grid.md#filter-row-filters-per-column)) |
| Ctrl+Shift++ / Ctrl+Shift+− | Expand Fully / Collapse Unselected |
| Ctrl+Alt+T | Change the type of the selected row |
| Ctrl+Alt+W | Wrap in Element… (XML) |
| Ctrl+Alt+R | Edit as Raw Text… (XML) |
| Ctrl+Alt+X | Copy the XPath / JSONPath of the selected node |
| Ctrl+Alt+C | Copy the selected node as XML / JSON |
| Ctrl+Shift+C | Copy the cell content |

## XSLT Blocks (Graphic)

These work on the selected blocks of a stylesheet when the Graphic view shows **Blocks**.

| Shortcut | Action |
|----------|--------|
| Up / Down | Select the previous / next row |
| Left / Right | Fold / unfold, then go to the row around it / the first row inside |
| Enter, F2 | Edit the value in place (also a double-click on it) |
| Enter, Tab / Shift+Tab, Escape | While editing: write the value / write it and go to the next / previous value of the row / leave it as it was |
| Shift+Enter | While editing: new line |
| Delete | Delete the selected blocks |
| Ctrl+C / Ctrl+X / Ctrl+V | Copy / cut as XSLT source / paste XSLT source after the selection |
| Ctrl+D | Duplicate |
| Alt+Up / Alt+Down | Move among the blocks of the same level |
| Ctrl+Shift+E | Wrap in a loop, a condition or an element |
| Ctrl+Enter | While editing an expression: open the expression builder |

In the [expression builder](../guides/transform-query/xslt-blocks.md#build-an-expression):

| Shortcut | Action |
|----------|--------|
| Tab / Shift+Tab | Next / previous field or button, also out of the XPath text |
| Left / Right | Previous / next step, on a step |
| Enter | On a step: go to its fields. On a button or list: press or open it. In a field: apply |
| Delete | Remove the step, on a step |
| Ctrl+Space | Suggestions in the XPath text |
| Ctrl+Enter | Apply |
| Escape | Close the opened input or function list, then the builder |

## Large File Viewer

These work in the [Large File Viewer](../guides/edit-xml/large-files.md).

| Shortcut | Action |
|----------|--------|
| Ctrl+G | Go to a line (Text tab) |
| Ctrl+F | Search the file (Text tab) |
| F3 / Shift+F3 | Next / previous hit |
| Ctrl+L | Go to an element by its path in the Structure tab (XML) |
| Ctrl+C | Copy the selected rows (Text tab) |
| Ctrl+F2 | Toggle the bookmark on the selected row (Text tab) |
| F2 / Shift+F2 | Next / previous bookmark (Text tab) |
| Ctrl+Shift+1 … Ctrl+Shift+9 | Set / remove quick bookmark 1 … 9 on the selected row (Text tab) |
| Alt+← / Alt+→ | Back / forward through the places you jumped from and to (Text and Structure tabs) |

## Search in Every View

Pressing **Ctrl+F** opens an inline search bar with up/down chevron arrows for Find Previous / Find Next (Enter / Shift+Enter work too). The search works in the **Text**, **Tree** and **Graphic** views. In the structured views it searches the nodes themselves — for XSD schemas that is element/attribute/type names, documentation and appinfo, type references, fixed/default values, enumeration and facet values, and comments; for XML instances in the Graphic grid it is element names, attribute names, and values (also inside embedded table cells); for JSON documents (Tree and Graphic) it is keys and values. A match hidden inside a collapsed branch is revealed automatically (ancestors expand), selected, and scrolled into view; matches wrap around when you reach the end. Switching the view mode or tab while the bar is open re-targets the search to the active view. **Replace** is available in the Text view only — in Tree/Graphic views the replace toggle is disabled. In an HTML document's **Preview**, Ctrl+F searches the underlying markup text, not the rendered page. See [XML Editor Features](../guides/edit-xml/find-replace.md) for details.
