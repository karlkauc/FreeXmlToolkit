# Properties Inspector

Property editing works in **all** views - for XML files in Text, Tree, and
Graphic, and for XSD files in the **Text** view as well as the Tree and Graphic views
(see [XSD Files](#xsd-files) below). For JSON files the inspector edits keys and values
from the Tree and Graphic views (see [JSON Files](#json-files) below).

The inspector is not fixed-width: drag the divider line
between the editor and the inspector to make it wider (handy for long XPaths, attribute
values, or documentation). The width is remembered across restarts - see
[Resizing and collapsing the side panels](../get-started/workspace-tour.md#collapsing-the-side-panels).

![Properties inspector](../img/unified-shell-inspector.png#only-light)
![Properties inspector](../img/unified-shell-inspector-dark.png#only-dark)
*The Properties inspector for an XML element with a bound schema: node header with validation
pill and ancestor path, then the value, the attributes and the schema facts.*

While nothing is selected, the inspector shows a short hint instead of empty sections:
*"Open a document to see the properties of its nodes here."* when no document is open, and
*"Select a node in the Tree or Graphic view to see and edit its properties."* (or, in the
Text view, a hint to place the caret on an element) when no node is selected.

## Layout of the inspector

From top to bottom:

- **Top bar** - the title **PROPERTIES**, a **star** button and a **⋮** menu.
  - The **star** adds the active file to [Favorites](../guides/edit-xml/favorites.md) (or removes it, when it
    is already a favorite). It is greyed out for a document that has never been saved.
  - The **⋮** menu offers **Copy XPath**, **Copy Node (XML)**, **Expand All Sections** and
    **Collapse All Sections** (the two copy actions are also buttons in **NODE & XPATH**).
- **Node header** - an icon for the kind of node, the node's **name**, a subtitle such as
  *Element · xs:string* (kind · type), and the **validation pill**: **Valid**, the number of
  errors, or *Well-formed · no schema bound*. **Click the name to rename the node** in place
  (only for nodes that have a name). For an XML element, a line below shows its **ancestors**
  (*root › order ›*); click one to select it. Deep paths keep the root and the three nearest
  ancestors.
- **Sections** - collapsible sections with a full-width title bar. Each row shows the property
  name on the left and its value on the right. The inspector **remembers which sections you
  collapsed**, also after a restart.

**Editing in place:** editable values (type, minOccurs/maxOccurs, use, form, fixed, default, …)
look like plain text until you point at them or click them - then the field frame, the
drop-down arrow or the spinner buttons appear. Values without that hover effect are read-only.

A section is shown only when it has content for the selected node - empty sections are left
out. The order depends on what is selected.

**XML and JSON nodes** - what you edit comes first, the schema declaration last:

| Section | Content |
|---------|---------|
| **PROBLEMS** | The validation problems of the node - for XML those reported on the element's line, for JSON those naming the value (only when there are any; the title shows the count). Click one to show it in the current view |
| **VALUE** | The element text, or the JSON value with its type (see [XML Files](#xml-files) and [JSON Files](#json-files)) |
| **JSON SCHEMA** | What the bound JSON Schema says about the value |
| **ATTRIBUTES** | The list of **attributes**, **DECLARED, NOT SET** and the row to add one |
| **CHILDREN & SIBLINGS** | **VALID CHILDREN** (for JSON: **VALID PROPERTIES**) and **SIBLINGS** as chips |
| **CONTENT** / **PROCESSING INSTRUCTION** / **XML DECLARATION** | The text of comments, CDATA sections, processing instructions and the XML declaration |
| **DOCUMENTATION & REFS** | The schema documentation, *Since* / *Deprecated*, appinfo |
| **NODE & XPATH** | **Kind**, **Namespace**, **Depth** (the nesting level; the root element is 0), **Position** *Ln x · Col y* (Text view only), and the **XPath** in a code box with the **Copy XPath** and **Copy Node (XML)** buttons |
| **NAMESPACE** | Edit the element's namespace **prefix** and **URI** (collapsed by default) |
| **TYPE & FACETS**, **CARDINALITY & USE**, **DEFAULT & FIXED**, **CONSTRAINTS** | The schema declaration: type, facets, occurrences, **Order** (e.g. *3 of 3 · sequence*), default, fixed, nillable, identity constraints - see [Editing the bound schema from the XML document](#editing-the-bound-schema) |

**XSD nodes** - what defines the node first, its path and the view settings last:

| Section | Content |
|---------|---------|
| **PROBLEMS** | The validation problems reported on the node's start tag (only when there are any). Click one to show it |
| **SCHEMA** | For the `xs:schema` root: target namespace, version, form defaults, imports and includes |
| **DEFINITION** | What defines nodes that are no element, attribute or type - see [Definition rows](#xsd-definition) |
| **TYPE & FACETS** | **Ref** (shown for a local element / attribute that refers to a global one), **Type**, base type, derivation, **facets** |
| **CARDINALITY & USE** | minOccurs / maxOccurs, use, form, **Order** |
| **DEFAULT & FIXED** | default, fixed, nillable |
| **DERIVATION** | abstract, substitution group, block, final, mixed |
| **CONSTRAINTS** | identity constraints and assertions of the node (add, delete) |
| **USED IN** | every reference to a global type, element or group; click one to select it |
| **DOCUMENTATION & REFS** | multi-language documentation and appinfo |
| **WILDCARD** | namespace and processContents of `xs:any` / `xs:anyAttribute` |
| **NODE & XPATH**, **DISPLAY** | kind, depth, namespace, schema XPath; the diagram settings |

The **Namespace** row in NODE & XPATH shows the URI, marked *(default)* for an unprefixed
namespace, otherwise *prefix → URI*. An undeclared prefix shows as *prefix → (unbound)*, an
element without a namespace as *(no namespace)*. For an XSD declaration the row shows the target
namespace for global and qualified declarations, and *(no namespace)* for unqualified local ones.

## Copying the XPath or the node

The **NODE & XPATH** section shows the selected node's XPath in a code box:

- **Copy XPath** - click the **Copy XPath** button next to the code box, or **click the XPath
  itself**, to copy the positional XPath (e.g. `/root/item[2]`) to the clipboard. Elements with a
  namespace prefix keep it (`/xsl:stylesheet/xsl:template[2]`); the header shows the qualified
  name too.
- **Copy Node (XML)** - the second button next to the code box; copies the selected node's XML
  serialization. With a repeating group selected as a whole in the XML grid (its name cell), it
  copies every member of the group, one per line.

Both actions are also in the **⋮** menu of the top bar. In the Text view they act on the element
enclosing the caret; in the Tree/Graphic views they act on the selected node. For an **XSD** node
selected in the Tree or Graphic view, Copy XPath copies the schema XPath and Copy Node copies the
XSD source of that node; for **JSON** they copy the JSONPath and the JSON source.

## Facets and attributes lists

Facets (in **TYPE & FACETS**) and attributes (in **ATTRIBUTES**) are shown as framed
lists that you edit directly:

- **Click a value** to edit it. **Enter** saves the change, **Esc** cancels it.
- For attributes, **click the name** to rename the attribute.
- **Point at a row** to show its **trash** icon; click it to delete the facet or attribute.
- **Add** a new entry with the row below the list (facet kind or attribute name, value, **Add**).
- **Inherited facets** (from a base type) are shown in *italics* and cannot be edited here.
- **Nodes of a named type** selected inside a type frame of the Graphic view are read-only: a
  note above the sections names the type, and **Edit type** opens it in the type editor (see
  [Named Types in Frames](../guides/design-schemas/graphic-view.md#named-types-in-frames)).
- **Long values wrap** onto several lines instead of being cut off. The row's tooltip shows the
  full value, plus where it comes from (*inherited from the referenced named type* or
  *defined by the schema*).
- **Keyboard:** press **Tab** to move to a row; **Enter** edits its value and **Delete** removes
  the row.

## XML Files

When an XML file is open, the Properties sidebar (Ctrl+Shift+P) shows the selected node and
lets you edit it from whichever view you are in:

- **Text view** - Move the text caret into an element to select it - the element under the
  caret, also when several elements share a line (in the line's leading whitespace, the element
  that starts on it). The inspector shows the
  element's name, namespace, attributes, and text as editable fields. Edits round-trip into the
  source as a minimal change that preserves your caret and scroll position. If the caret is not
  inside a well-formed element, the inspector falls back to a read-only name/XPath view. When you
  switch back to the Text view, the inspector shows the node at the caret again right away.
- **Tree view** - Click any node (element, text, comment, CDATA, or processing instruction) to
  edit its properties.
- **Graphic view** (the grid) - Select a row to edit its properties. The grid also handles
  structural editing (adding, deleting, and moving nodes) through its right-click context menu.
- **Graphic view of a stylesheet** (the [blocks](../guides/transform-query/xslt-blocks.md)) - Select a row or a value in it.
  The section **Example Values** lists what the block gives in each pass with your input; click a pass to show it in the rows.

All three views share one in-memory model per open document, so your edits and Undo/Redo
history are preserved when you switch between Text, Tree, and Graphic.

**The value of an element** is edited in **VALUE**. The text field takes several lines:
**Ctrl+Enter** (or leaving the field) saves the text, **Esc** brings back the value it had when
you started. An element with child elements has no text field; a note says how many child
elements it has and that its text is edited in the Text view.

**PROBLEMS** lists the problems of the last validation that are reported on the line where
the element starts - the same match as the red markers in the grid. Click one to show it in the
view you are in.

**With a bound XSD schema**, the inspector also shows what the schema says about the selected
element. **VALUE** adds:

- a **drop-down** instead of the text field when the schema allows a fixed set of values (an
  enumeration, or `xs:boolean`). Picking a value sets it at once. A current value outside the
  set stays shown, and the check below says what is wrong;
- a **value check** - *"Value matches the schema facets"* in green, or an amber warning such
  as *"Value should be one of: …"* - that follows your typing, before the value is saved;
- **EXAMPLE VALUES** as chips (`xs:example` values from the schema) - click one to set it as
  the element's text. Without examples, the enumeration values are offered by the drop-down;
- **nil (no value)** for a nillable element: it sets `xsi:nil="true"`, empties the element and
  declares the `xsi` prefix when needed - one undo step. Clear it to remove `xsi:nil` again;
- **Use default: …** when the element is empty and the schema declares a default, or
  **Use fixed value: …** when the text differs from a fixed value.

**ATTRIBUTES with a bound schema:** each attribute row shows its declared type as a small badge
(`*` marks a required attribute). Attributes the schema does not declare are marked
**undeclared**. A value that does not fit the declared type gets a **warning icon**; its tooltip
says why. For an attribute with enumerated values or of type `xs:boolean`, the value editor is a
drop-down. Below the list, **DECLARED, NOT SET** shows chips such as **+ id \*** for declared
attributes that are missing - click one to add the attribute. Required ones are highlighted, and
a default or fixed value is filled in for you.

**CHILDREN & SIBLINGS** (the [entry helpers](../guides/edit-xml/grid.md#entry-helpers)):

- **VALID CHILDREN** as chips - click one to add that child element at its schema position
  (*None* for a container element that allows no children). A **required child that is
  missing** is shown in red;
- **SIBLINGS** as chips - the elements allowed next to the selected one; click inserts after
  it, right-click offers *Insert Before the Selection* / *Append to the Parent*. In both lists
  required elements carry a `*` and elements that cannot occur again are greyed out.

**DOCUMENTATION & REFS** shows the element's **documentation** from the schema (or *"No
documentation in the schema"*), *Since …* / *Deprecated: …* and the schema's **appinfo**.

At the end, **TYPE & FACETS**, **CARDINALITY & USE**, **DEFAULT & FIXED** and **CONSTRAINTS** show the
declaration: Type, Base type, Derivation (including the **list item type** or the **union member
types**), the facets (several **enumeration** values in one row, e.g. *4 values*, listed in its
tooltip), minOccurs/maxOccurs/Use, Order, **nillable**, **default** and **fixed** values, and the
identity constraints, assertions and type alternatives. Where the declaration is editable you
can change many of these right here - see
[Editing the bound schema from the XML document](#editing-the-bound-schema).

### Editing the bound schema from the XML document {#editing-the-bound-schema}

For an XML element with a bound XSD, **TYPE & FACETS** starts with a box such as
*Declared in order.xsd · local element · type AmountType* and an **Open in schema** link. The
link opens the XSD in the **Graphic** view, expanded along the element's path in the document
(root element › … › element), and selects exactly this card - also when the schema has several
local elements with the same name or the element sits in a named type used in several places.

When the declaration is editable, these inspector fields change **the declaration in the XSD**
(not the XML): **Type**, **minOccurs/maxOccurs**, **Nillable**, **Fixed**, **Default** (in
DEFAULT & FIXED), the **facets** (add, edit, delete) and the **documentation/appinfo**. What happens:

1. The XSD opens as a background tab - your XML document stays in front.
2. The change is one undo step in the XSD tab, and the XSD tab shows as unsaved.
3. Save the XSD. The XML document's schema facts (value check, example values, attribute
   information) are then reloaded.

Things to know:

- The **Type** field here is the same [type picker](#type-picker) as in the XSD inspector: it
  lists the schema's own types and the XSD built-in datatypes and explains the highlighted one.
- If the element uses a **named simple type**, its facets are the facets of that type. The list
  says so: *"Facets of the named type T – a change applies to every element of that type"*.
- Before you change a type or a global declaration that is used in several places, the inspector
  asks once for confirmation (**Change T**).
- Some declarations are **read-only**, with a note:
  - *"Read-only: declared in an included or imported schema."*
  - *"Read-only: a cached copy from the Schema Library."* (also for read-only files)

## XSLT Files {#xslt-files}

For a stylesheet the pane knows XSLT 3.0. The order is PROBLEMS, ATTRIBUTES, **XSLT**, **DEBUG**,
then VALUE (only where there is text: `xsl:text`, literal text) and DOCUMENTATION.

- **What an instruction is** - DOCUMENTATION describes the selected `xsl:` instruction, and each
  attribute's tooltip describes the attribute (`*` = required). An attribute XSLT 3.0 does not
  define for the instruction is marked **undeclared**. **DECLARED, NOT SET** offers the
  instruction's other attributes as chips (required ones first); attributes with fixed values
  (`yes` / `no`, `method`, …) get a drop-down.
- **XPath checks** - `select`, `test`, `group-by`, `use`, `value` and the other expression
  attributes are compiled when shown; one that does not compile gets a warning icon with the
  message. Attribute value templates (`{…}` in literal result elements and in `name`, `href`,
  `format`, … of instructions) are checked the same way. The stylesheet's own functions,
  variables and prefixes are not known to this check and are not reported.
- **XSLT** - what the instruction is connected to, across the stylesheet and its included and
  imported modules (every entry is a link that opens the place):
  - a **template rule**: its mode, its priority (written, or the default per pattern alternative,
    e.g. *0.5 (default)*), other rules with the **same pattern in the same mode** (a conflict,
    shown in amber) and how many rules the mode has;
  - a **named template**: where it is called (`xsl:call-template`); an `xsl:call-template`: the
    template it calls;
  - `xsl:apply-templates`: its mode and the template rules of that mode;
  - `xsl:function`, `xsl:key`: where they are used; a global `xsl:variable` / `xsl:param`:
    where `$name` is used (a local one: within its parent);
  - `xsl:include` / `xsl:import`: the module, with a link to open it.
- **DEBUG** (saved stylesheets) - **Breakpoint on line N** sets or removes the breakpoint on the
  instruction's line, as the gutter does; with a breakpoint, **Enabled** and a **Condition**
  (XPath, checked before it is saved). After a debug run the section says how often the line ran,
  or that it never ran.
- **PROBLEMS** - the findings of the stylesheet's check while typing (and of a validation) on
  any line of the instruction's start tag.

## Schematron Files {#schematron-files}

For a Schematron schema the pane knows ISO Schematron and Schematron Quick Fixes (SQF). The order is
PROBLEMS, ATTRIBUTES, **SCHEMATRON**, VALUE, **DEBUG**, then DOCUMENTATION.

- **What an element is** - DOCUMENTATION describes the selected `sch:` or `sqf:` element, each
  attribute's tooltip describes the attribute (`*` = required; an attribute ISO Schematron does not
  define is marked **undeclared**). **DECLARED, NOT SET** offers the missing attributes as chips;
  `queryBinding`, `role`, `abstract` and the SQF choices get a drop-down.
- **Expression checks** - `test`, `context`, `select`, `value`, `path`, `subject` and the SQF
  `match` / `use-when` are compiled when shown; one that does not compile gets a warning icon. A
  rule's context is an XSLT pattern: type patterns and `document-node(…)` are not judged.
- **Checked while typing** - after a pause in typing the schema is checked (XML syntax, structure,
  XPath, semantics, best practice) and the findings appear in the PROBLEMS panel (source
  *Schematron*) and, for the selected element, in the pane's PROBLEMS section. The setting
  `schematron.liveCheck=false` switches it off.
- **The message** of an `sch:assert`, `sch:report` or `sch:diagnostic` is shown and edited in
  VALUE as one line of text: `<sch:value-of select="E"/>` is written `{E}`, `<sch:name/>`
  `{name()}`, `<sch:name path="P"/>` `{name(P)}`; literal braces are doubled (`{{`, `}}`).
  **Ctrl+Enter** or leaving the field saves it (one undo step); the `{…}` parts are checked while
  you type. A message with other markup (`sch:emph`, a comment, …) is shown read-only - edit it in
  the Text view.
- **SCHEMATRON** - what the element is connected to, each entry a link to its line:
  - a **rule**: its pattern, the phases the pattern is active in, and other rules with the **same
    context in the same pattern** (shown in amber - only the first rule whose context matches a
    node checks it, the later ones never fire for those nodes);
  - an **assertion, report or rule**: its Quick Fixes (`sqf:fix`) and diagnostics, a name that is
    not defined marked *not defined*;
  - a **pattern**: its number of rules, the abstract pattern of `is-a`, the patterns that
    instantiate an abstract one, its phases; a **phase**: its active patterns, whether it is the
    default phase;
  - `sch:let`: where `$name` is used; `sch:ns`: where the prefix is used; `sch:diagnostic`,
    `sqf:fix`: where they are referenced; `sch:include` / `sch:extends href`: the file, to open.
- **DEBUG** (saved schemas) - the breakpoint on the element's line, its condition and the last
  debug run's coverage, as for [XSLT](#xslt-files).

## XProc Files {#xproc-files}

For an XProc pipeline the pane knows XProc 3.0 - the core elements and the standard steps. The
order is PROBLEMS, ATTRIBUTES, **XPROC**, VALUE (only where there is text, e.g. in `p:inline`),
then DOCUMENTATION.

- **What a step is** - DOCUMENTATION describes the selected element; for a step also its ports
  (*Inputs: source (primary, sequence), stylesheet · Outputs: result (primary, sequence),
  secondary*). A step the bundled engine cannot run (`p:validate-with-xml-schema`,
  `p:xsl-formatter`, `p:validate-with-json-schema`) or the default restrictions refuse
  (`p:os-exec`, `p:run`, `p:http-request`) says so. Each option has its description as tooltip
  (`*` = required, an unknown one is marked **undeclared**); **DECLARED, NOT SET** offers the
  missing options as chips, options with fixed values get a drop-down.
- **Expression checks** - `select`, `test` and `use-when` are compiled when shown, value templates
  (`{…}` in other attributes, e.g. `href="{$dir}/out.xml"`) too; one that does not compile gets a
  warning icon. `match` patterns are not judged.
- **Checked while typing** - after a pause in typing the pipeline is **compiled with XML Calabash,
  not run** (nothing is read from the network, no step runs): static errors - an unknown step,
  port or option, a wrong connection - appear in PROBLEMS with their line (source *XProc*; Calabash
  reports the first one), together with refused and unavailable steps. Errors that only show when
  the pipeline runs (e.g. in an expression) are still reported by **Run Pipeline**. The setting
  `xproc.liveCheck=false` switches the check off.
- **XPROC** - how the step is connected, each entry a link to its line:
  - **Input *port*** - where it reads from: the step and port of a `p:pipe` (also `pipe="port@step"`),
    a file (`href`, `p:document`), an inline document, `p:empty` - or, for a primary input without a
    binding, the **default readable port** marked *(implicit)*: the previous step's primary output,
    the pipeline's primary input for the first step, the current document of `p:for-each` or the
    current part of `p:viewport`. A secondary input without a binding is shown as *not connected*.
  - **Output *port*** - who reads it: the steps that `p:pipe` to it, the next step through its
    primary input *(implicit)*, or for the last step the pipeline's primary output.
  - For `p:declare-step` its declared inputs and outputs (`*` = primary) and **Steps** - the steps
    of the pipeline in order; the same list for a compound step (`p:for-each`, `p:group`, …).
  - `p:option` / `p:variable`: where `$name` is used; `p:pipe`: the step it reads; an `href`
    (`p:import`, `p:with-input`, `p:document`, `p:load`, …): the file, to open.

## XQuery and XPath Files {#xquery-files}

For a query document (`.xq`, `.xquery`, `.xqm`, `.xqy`, `.xpath`) the pane shows the construct at
the caret - read from the query text itself, so it also works while the query does not compile.
The order is PROBLEMS, **XQUERY** (XPATH for an XPath file), DOCUMENTATION, DEBUG, then POSITION.

- **What it is** - the header names the construct: a variable (global, external, parameter,
  `for`, `let`, `at`, `count`, quantified, `case`, window) or a reference to one, a function
  declaration (`local:total#1`, its return type), a call of a built-in, own or imported function
  (with the number of arguments), a clause keyword, a namespace declaration, an import, an option,
  or an element constructor.
- **DOCUMENTATION** - the xqDoc comment (`(:~ … :)`) and the signature of an own function or a
  global variable; for a built-in function its description and signatures from the function
  catalog, with a note when the XPath version the query runs with does not have it; a sentence on
  what a keyword (`for`, `group by`, `typeswitch`, `try` …) or a binding does.
- **XQUERY** - the connections, each a link to its line:
  - a variable: where it is used (in scope - a `let` inside parentheses is not visible after
    them); a reference: where it is declared and its other uses, or that no declaration is in scope;
  - a function: its parameters with types, return type, annotations, **Called by** (with the
    function or *query body* each call is in) and **Calls**; recursion is named in the header;
  - a call: the declaration (or the declarations with another arity), the other calls; for an
    imported function the `import module` and its file to open;
  - a namespace or import: the namespace, the files of `at "…"` (to open, a missing one is
    marked) and where the prefix is used.
- **Module overview** - away from any construct (the version line, blank lines, the start of the
  body): version, module namespace of a library module, imports, namespaces, external and global
  variables, functions and where the query body starts.
- **PROBLEMS** - the findings of the construct's lines. While you type, the query is compiled, not
  run (with the run target's prefixes and the XQuery version from the settings), and the result
  goes to the PROBLEMS panel (source *XQuery*) together with hints a compiler does not give: a
  variable or function that is declared but never used, a call of an own function with a wrong
  number of arguments, a module location that does not exist, a declared `xquery version` that
  differs from the one the query runs as. `xquery.liveCheck=false` switches the list off; the wavy
  marks in the editor stay.
- **DEBUG** - the breakpoint of the line (on, enabled, condition), as for XSLT.

## HTML Files {#html-files}

For an HTML page (`.html`, `.htm`, `.xhtml`) the pane shows the element at the caret the way a
browser reads the page: `<br>`, `<img>`, `<meta>` have no content, a `<p>` or `<td>` ends where the
browser ends it, and the `<tbody>` the browser adds is in the path. In the **Preview** a click on an
element selects it. The order is PROBLEMS, ATTRIBUTES, **HTML**, VALUE, DOCUMENTATION, NODE.

- **What it is** - the header names the element and what it is (*Heading 1*, *Image*, *Data
  cell*) with its id and classes; DOCUMENTATION describes it, and each attribute has its
  description as tooltip.
- **ATTRIBUTES** - change, rename, delete and add attributes; keyword values (`target`, `rel`,
  `loading`, `type` …) come as a drop-down, obsolete presentational attributes (`align`,
  `bgcolor` …) are marked. **DECLARED, NOT SET** offers the element's attributes as chips, those it
  should have first (`*`: `alt` on `img`, `lang` on `html`, `href` on `a`, `type` on `button` …).
  The page is never re-serialized: each change edits the start tag in the text - the quotes and
  everything else stay as written, one undo step.
- **VALUE** - the text of an element that holds only text, edited in place (`<`, `&` escaped).
- **HTML** - the connections, each a link:
  - **Links to** - what `href`, `src`, `action`, `poster` point to: `#id` jumps to the element, a
    local file opens, a web address opens in the browser; a missing target is marked;
  - **Refers to** - the ids named by `for`, `list`, `headers`, `aria-labelledby` …;
  - **Referenced by** - the elements pointing at this element's id, and other elements with the
    same id (an error) or the same classes;
  - **CSS rules** - the rules of the page's `<style>` elements and of local style sheets that
    match the element (pseudo-classes such as `:hover` count as matching), with their line.
- **Page overview** - on `<html>`, `<head>` or outside any element: title, language, character
  set, viewport and description, the style sheets and scripts, the outline of the headings
  h1–h6, and how many images (without `alt`), links and forms the page has.
- **NODE** - the element's CSS selector and its XPath (`/html/body/table/tbody/tr/td[2]`).
- **PROBLEMS** - checked while typing and listed in the PROBLEMS panel (source *HTML*): the
  parser's errors, duplicate ids, links to an id or a local file that does not exist, references to
  missing ids, images without `alt`, skipped heading levels, obsolete elements and attributes, a
  page without `lang` or `<title>`. `html.liveCheck=false` switches the check off.

## XSD Files

When an XSD (schema) file is open, the Properties sidebar shows the selected schema node and
lets you edit it from whichever view you are in. XSD files have the same three views - **Text**,
**Tree**, and **Graphic** (for XSD, the Graphic view shows the schema diagram):

- **Tree** and **Graphic** views - Select a schema node to edit its name, type,
  cardinality/occurrence, use, form, constraints, documentation, and facets.
  Compositors (`xs:sequence`, `xs:choice`, `xs:all`), group references and `xs:any` show
  editable **minOccurs/maxOccurs** and their **Order** in **CARDINALITY & USE**. When all facets
  of an element or attribute come from a named type, the add row is replaced by the hint
  *"Facets come from T – click to edit them there."*; clicking it selects that type.
- **Text** view - Move the text caret into an XSD construct (such as an `xs:element`,
  `xs:complexType`, `xs:simpleType`, `xs:attribute`, a compositor, or a facet) to select the
  matching schema node and edit the same properties you would in the Tree and Graphic views -
  without leaving the source editor. Edits round-trip into the schema text as a minimal change
  that preserves your caret and scroll position and keeps the file's formatting (indentation,
  attribute order, quotes, comments) - only what the edit changed is written. If the caret is not inside a recognizable
  construct (for example inside an `xs:annotation`, a comment, or blank space), the pane falls
  back to a read-only caret/XPath view.

The **node header** names the kind and the type that matters for it - *Element · xs:string*,
*Element · ref other*, *Restriction · xs:string*, *List · Code* - and below it the node's
**ancestors** (*schema › root › complexType › sequence ›*); click one to select it.

**Choices instead of free text:**

- **Ref** and **Substitution group** are drop-downs of the schema's global elements (for an
  attribute's ref: its global attributes), named the way the type picker names the schema's own
  types. You can still type a name.
- **Block** and **Final** are checkboxes - *extension*, *restriction* and, for an element's
  block, *substitution*. `#all` checks all of them. A simple type's final is the checkbox
  **#all**.
- **Use**, **Form**, the wildcard's **Process contents** and the schema's form defaults list
  their two or three valid values and take no other text.
- The wildcard's **Namespace** offers `##any`, `##other`, `##targetNamespace` and `##local`.

### Definition rows {#xsd-definition}

**DEFINITION** edits what defines a node beyond name, type and occurrence - each change is one
undo step, and a change the schema rules refuse is reported instead of applied:

| Node | Rows |
|------|------|
| `xs:restriction`, `xs:extension` | **Base** (type picker) |
| `xs:list` | **Item type** (type picker) |
| `xs:union` | **Member types** (separated by spaces) |
| `xs:key`, `xs:unique`, `xs:keyref` | **Selector**, **Fields** (one per line), for a keyref **Refers to** (the schema's keys and uniques) |
| `xs:assert` | **Test** (Ctrl+Enter saves), XPath default namespace |
| `xs:alternative` | **Test**, **Type** |
| `xs:import` | **Namespace**, **Location** |
| `xs:include`, `xs:redefine`, `xs:override` | **Location** |
| `xs:notation` | **Public ID**, **System ID** |
| `xs:openContent`, `xs:defaultOpenContent` | **Mode** (interleave / suffix) |
| group / attribute group reference | **Ref** (the schema's global groups / attribute groups) |

### Choosing a type with the type picker {#type-picker}

The **Type** row of an element or attribute is a text field with a chevron button that opens a
list of every type you can reference - in the Text, Tree and Graphic view alike. The same field
sits in the small dialog behind **Change Type…** in the right-click menu of the Graphic view (the
schema diagram) and of the Tree view, pre-filled with the current type, and in the
[SimpleType Editor](../guides/design-schemas/types.md#simpletype-editor) for the base type, the list item type and new
union member types - there it offers simple types only.

The list is grouped under section headers:

- **Simple types** and **Complex types** defined in the schema itself, in included schemas and
  in imported schemas. Imported types carry the namespace prefix your schema declares for their
  namespace (for example `cmn:Money`). If the schema declares no prefix for that namespace, the
  bare name is shown and the detail pane reminds you to add an `xmlns` prefix for it before
  referencing the type.
- **Built-in XSD datatypes** - all of them, grouped by category: Any, String, Numeric, Date &
  Time, Binary, Boolean, URI & Names, IDs & References. They use the prefix your schema actually
  uses (`xs:` or `xsd:`). The XSD 1.1 additions (`dateTimeStamp`, `dayTimeDuration`,
  `yearMonthDuration`, `precisionDecimal`) are included and marked as *XSD 1.1 only*.

Each row shows the type's name and a one-line summary - a short description for a built-in
type, otherwise its make-up such as *restriction of xs:string*, *extension of BaseType* or
*sequence*. The **detail pane** on the right explains the highlighted type: what kind of type it
is (built-in with its category, simple or complex), its description or `xs:documentation`
(English preferred), base type and derivation (restriction / extension / list / union), facts
such as enumeration values, patterns, length limits, *abstract*, *mixed content*, the content
model and the number of attributes, where it comes from (*Imported from common.xsd*, *Included
from …*), an example value for built-in types, and notes such as *XSD 1.1 only* or *not
supported by Xerces* (for `precisionDecimal`). Point at a row to read its explanation; click it
or press **Enter** to pick it.

Working with the field:

- **Type to filter.** The list opens as you type and narrows to matching names. Exact matches
  come first, so typing `xs:int` highlights `xs:int`, not `xs:integer`.
- **Open the full list** with the chevron button, **↓** or **Ctrl+Space** - the current type is
  highlighted.
- **↑ / ↓** move through the list, **PageUp / PageDown** jump eight rows at a time, **Enter**
  picks the highlighted type, **Esc** closes the list; a second **Esc** reverts an edit you have
  not committed yet.
- **Free text still works.** When nothing in the list matches, **Enter** commits exactly what
  you typed - useful for a type reference the picker does not know.

A picked type is applied like every other inspector edit: one undo step (Ctrl+Z), written into
the schema text right away. If the element defines its own content (for example a sequence of
child elements), a dialog asks before the type replaces it, and **Cancel** shows the previous type
again. For an element or attribute reference the field is locked. See
[Only Valid Changes](../guides/design-schemas/graphic-view.md#only-valid-changes).

**USED IN** (in **DOCUMENTATION & REFS**) shows where a node is used:

- For a **global** type, element or group, it lists every place that references it. Click an
  entry to select the referring node in the Tree or Graphic view.
- For a **local** declaration, it shows the global component that contains it.

All three XSD views share one in-memory schema model, so your edits and Undo/Redo history are
preserved when you switch between Text, Tree, and Graphic. Structural editing (adding, deleting,
and moving nodes) remains a Tree/Graphic capability through the right-click context menu.

## JSON Files

When a JSON or YAML file is open, the Properties sidebar shows the selected value - in every
view: in the **Text** view the value at the caret (key or value; documents up to 8 MB), in the
**Tree** and **Graphic** (grid) views the selected node. The order is the one for
[XML and JSON nodes](#layout-of-the-inspector): PROBLEMS, VALUE, JSON SCHEMA, CHILDREN &
SIBLINGS, then NODE & XPATH.

- **Header** - the **key** (editable for object properties - click it to rename; duplicate keys
  are refused; array items `[0]`, `[1]`, … and the root `$` have none), the kind (*Object*,
  *Array*, *String*, *Number*, *Boolean*, *Null*) and the type the schema expects
  (e.g. *Number · integer*). Below it the **ancestors** (*$ › items ›*); click one to select it.
- **PROBLEMS** - the problems of the last validation that concern this value (the JSON Schema
  validator names the value's place); click one to show it.
- **VALUE** - the scalar's value. Its type is kept, so a number must stay a number: text that
  does not fit is **not saved, and the pane says why** (*Not saved: this value is a number …*).
  A `null` has no text to edit. For an object or array the pane says how many properties or
  items it has.
  - **Type** - converts the value to another JSON type (string, number, boolean, null, object,
    array) - one undo step. The root value keeps its type.
  - A **drop-down** replaces the text field for booleans and for values the schema restricts
    (`enum` / `const`); picking one sets it at once.
  - With a JSON Schema bound, a **value check** follows your typing: *Value fits the JSON
    Schema*, or what is wrong - the wrong type, a value outside the allowed ones, `minimum` /
    `maximum` / `exclusiveMinimum` / `exclusiveMaximum`, `multipleOf`, `minLength` /
    `maxLength`, `pattern`. It is help while typing; validation of the whole document stays the
    authority.
- **JSON SCHEMA** - what the schema says about the value: its title and description as text,
  then type, whether it is required, allowed values, default, format, limits (`minimum`,
  `maxLength`, `pattern`, …) and an object's declared properties (`*` = required).
- **CHILDREN & SIBLINGS** (with a JSON Schema) - **SIBLINGS** lists the properties the selected
  value's object may have, **VALID PROPERTIES** those of a selected object; required ones carry
  a `*`, present ones are greyed out, and a **required property that is missing** is shown in
  red. A click adds the property with a starting value from the schema (its `const`, `default`,
  or an empty value of its type) - SIBLINGS after the selection, right-click for before / at the
  end. Without a drop-down, **EXAMPLE VALUES** offers the allowed values as chips.
- **NODE & XPATH** shows the **JSONPath** (e.g. `$.items[1]`) instead of an XPath; click the
  value to copy it.

The inspector shares the document model with the grid, the tree and the text, so an edit here
is one undo step (Ctrl+Z) and is written back into the text immediately. Deleting, moving or
duplicating nodes is done in the grid's right-click context menu - see
[The Grid for JSON](../guides/json-grid.md).

## JSON Schema Files {#json-schema-files}

When a JSON document is a JSON Schema (it declares a json-schema.org `$schema`, or has `$defs` /
`definitions`, or `type` with `properties`), the pane reads it as a schema instead of plain JSON.
The order is PROBLEMS, **SCHEMA**, **REFERENCES**, VALUE, DOCUMENTATION, NODE.

- **What it is** - the header names the role of the value: *Root schema*, *Property · required*,
  *Definition*, *Items*, *anyOf branch* … with its type, or *Keyword of id* / *Value in required
  of Schema* for a keyword and its data. DOCUMENTATION shows the keyword's meaning (with a note when
  the schema's draft does not have it), or the schema's title and description.
- **SCHEMA** - the keywords of the schema the value belongs to (draft-07, 2019-09, 2020-12):
  change a value in place (`type` and `format` from a list, numbers and booleans checked, `"string,
  null"` becomes a type list, JSON for `enum` / `examples`), delete one, or add one with the chips
  under **ADD KEYWORD** - those that fit the schema's type (`pattern`, `minLength`, `format` for a
  string; `minimum` for a number; `items`, `minItems` for an array …). **Required** adds or removes
  a property in its parent schema's `required`. **EXAMPLE** shows a sample value of the schema,
  made by the sample generator. Each edit is one undo step.
- **REFERENCES** - `$ref` → its target (a missing one is marked, a file next to the schema opens);
  a definition → **Used by**, every `$ref` that points to it; a property → where it is listed in
  `required`; a name in `required` → the property, or that there is none.
- **Overview** on the root: draft, `$id`, the properties (`*` = required, with their type) and the
  definitions with how often each is used, all as links.
- **NODE** - also the **JSON Pointer** of the value (`#/$defs/item`), ready for a `$ref`.
- **PROBLEMS** - checked while typing (source *JSON Schema check*): against the draft's meta-schema
  (offline - the meta-schemas come with the application), plus what the meta-schema does not say:
  a `$ref` without target, a `required` name without property, a `default` / `const` / `examples`
  value that breaks its own schema, a `pattern` that does not compile, contradicting limits
  (`minLength` > `maxLength`), unused definitions, keywords of another draft (`definitions` in
  2020-12, `items` as a list), unknown keywords (often typos). `jsonSchema.liveCheck=false`
  switches the check off.

## YAML Files {#yaml-files}

A YAML value is shown like a JSON value - VALUE, the bound schema's rules, the siblings - plus what
YAML adds. The order is PROBLEMS, VALUE, JSON SCHEMA, **YAML**, CHILDREN & SIBLINGS, DOCUMENTATION,
NODE.

- **Several documents** - in a file with `---` each document is an instance of the schema on its
  own: the schema rules, the value check, the value list and the siblings work in every document,
  and problems name their document (*Document 2: must have a maximum value of 65535*).
- **YAML** - how the value is written (plain, quoted, `|` literal or `>` folded block, with what
  happens to the final line breaks) and how a plain value is **read** (text, integer, decimal number,
  boolean, null); an explicit tag (`!Ref`); an **anchor** (`&defaults`) with the aliases that use it,
  an **alias** with a link to its anchor; for a mapping with a merge key (`<<: *defaults`) what it
  merges, the keys it inherits (`host ← *defaults`) and those it overrides. **Change how it is
  written**: put a value YAML would misread in quotes, write a quoted text without quotes when
  that reads the same, or write a multi-line text as a `|` block. The JSON Pointer of the value is
  there too.
- **DOCUMENTATION** - the comments above the key and after the value.
- **NODE** - the value's yq path (`.db.pool`) next to its JSONPath.
- **Overview** - on a comment, a blank line, `---`, or in the Tree / Graphic view without a
  selection: the documents with their top-level keys, the bound JSON Schema and how it was found
  (declared in the file, project, Schema Library …) with **Bind a JSON Schema…** - it writes the
  `# yaml-language-server: $schema=…` comment (relative to the file) and binds it at once - and the
  anchors with how often each is used.
- **PROBLEMS** - checked while typing what Validate checks (syntax, each document against the
  schema), plus hints (source *YAML*): values read differently than they look or than YAML 1.1
  tools read them - `on`/`off`/`yes`/`no` (booleans in YAML 1.1), `010` (octal in 1.1), `1.10`
  (the number 1.1), `1:30` (base 60 in 1.1), `2024-01-01` (a date in 1.1) - and anchors nobody
  uses. `yaml.liveCheck=false` switches the check off.

## CSV Files {#csv-files}

For a `.csv` or `.tsv` file the pane shows the cell at the caret. The file is read leniently after
RFC 4180: the delimiter (`;` `,` tab `|`) and a header row are detected, fields may be quoted
(`"a;b"`, `""` for a quote, line breaks inside). The order is PROBLEMS, VALUE, ROW, COLUMN, FILE,
then POSITION.

- **What it is** - the header names the column (from the header row, else *Column C*) and says
  *Column C · Record 2* with the kind of values the column holds; on the header row *Column name ·
  Column C*. POSITION names the cell (`C3`, as in a spreadsheet).
- **VALUE** - the value as it reads (quotes removed). An edit is written back in place, in quotes
  when it needs them (delimiter, quote, line break, spaces at an end); one undo step.
- **ROW** - every column of the row as *letter · name = value*, each editable; a missing field is
  marked and filled with the delimiters up to it when you enter a value, a field beyond the last
  column is marked, and a value that does not fit its column carries a warning. On the header row
  the list is the **column names**, and editing one renames the column.
- **COLUMN** - the column's profile: the kind of its values (integer, decimal with point or comma,
  date in one of four formats, true/false, ISIN, LEI, IBAN, text - at least 60 % of the filled
  values decide), how many cells are filled, how many values differ, the range of numbers or dates,
  examples, and a link to the column name.
- **FILE** - delimiter and header row as detected - change them when the detection is wrong (for
  this session; the check follows) - the quote character, BOM, line endings, the number of records
  and columns, the columns as chips (kind and fill rate, a click goes to the column) and **Convert
  to XML / Excel…** (the Spreadsheet Converter).
- **PROBLEMS** - checked while typing (source *CSV*): an unclosed quote, a quote inside an unquoted
  field, rows with another number of fields, empty or repeated column names, values that do not fit
  their column (`7,99` among `12.50`, `31.01.2024` among ISO dates, a date that does not exist, an
  ISIN / LEI / IBAN with a wrong check digit; at most 20 per column), spaces at the ends of a
  field. When an extension checks the file (a FinDatEx template), it checks the values against the
  template's fields instead, so an internal issuer code in an LEI column is not reported when its
  type column says 9. `csv.liveCheck=false` switches the check off.

### The grid {#csv-grid}

A CSV document - a `.csv` / `.tsv` file, or an Excel sheet opened as CSV - opens in the **Graphic** view: the
file as a table. `csv.openAsGrid=false` opens CSV files in the Text view instead; the switch above the editor
changes the view at any time, and the place is kept (the selected cell becomes the caret and back).

- **Header** - the header row names the columns and stays in place while the rows scroll. Title rows above
  the real header (as in many template exports) are passed over; right-click a row → **Use Row as Header**,
  **No Header Row** or **Find Header Row Automatically** when the choice is wrong. A heading longer than the
  column shows in full as tooltip.
- **#** - the row's line in the text; for an Excel sheet opened as CSV that is its row in the workbook.
- **Marked cells** - the findings in the PROBLEMS panel (the CSV check while typing, a FinDatEx check, …) colour
  their cell: red for an error, orange for a warning, blue for a hint; the tooltip lists them. A finding that
  belongs to a row but no cell (a missing column) marks the row number. ↑ / ↓ in the grid's header jump to the
  previous / next marked cell, **Marked rows** shows only rows with one, and a click on a problem in the
  PROBLEMS panel selects its cell.
- **Editing** - type into a cell, or F2 / Enter / double-click; Enter or Tab writes the value, Escape drops it.
  Delete clears the selected cells, Ctrl+C copies them tab-separated, Ctrl+V pastes tab-separated values from
  the selected cell on (a spreadsheet's copy). Every change goes into the text - in quotes where needed,
  unchanged fields keep their writing - as one undo step.
- **Find value** - the field in the grid's header finds the next cell containing the text.

## Markdown Files {#markdown-files}

For a `.md` or `.markdown` file the pane shows the Markdown element at the caret - in the Text view,
or the block clicked in the **Preview** (the rendered Markdown, a view mode of its own). The order is
PROBLEMS, ELEMENT, LINKS, VALUE, then POSITION with the section's anchor.

- **What it is** - *Heading 2 · #setup*, *Link · other.md#part*, *Image*, *Reference link*,
  *Reference definition*, *Code block*, *Table cell · row 1, column 2*, *Task · open*, *Front
  matter*; the path above names the headings the element is under, as links.
- **ELEMENT** - its properties, each changed in the text (one undo step, the rest stays as
  written): a heading's level (`#` headings), text and anchor (`{#id}` added or changed); a link's
  text, target and title, an image's alternative text, source and title (for a reference link the
  definition's URL); a code block's language; a task's done mark; a table cell's value and its
  column's alignment; the front matter's values. A code block's code is in **VALUE**.
- **LINKS** - where a link points (a heading of this file, another file at its heading, a web
  address - each opens - or why it does not exist), a reference link's definition, who uses a
  definition, which links point to a heading.
- **Outline** - on a blank line: the headings as indented links, the front matter, the number of
  words (with the reading time) and of links, images, tables and code blocks.
- **PROBLEMS** - checked while typing (source *Markdown*): links and images to files that do not
  exist, anchors no heading has (also in a linked Markdown file), images without alternative text,
  references not defined or not used, skipped heading levels, more than one level-1 heading,
  anchors used twice, table rows with another number of cells, code fences never closed, front
  matter that is no valid YAML. `markdown.liveCheck=false` switches the check off.

## Text Files {#text-files}

For a plain text file - `.txt`, `.log`, `.properties`, `.ini`, `.conf`, `.env` or any other that
is no XML, JSON, YAML, HTML, CSV or Markdown - the pane shows the place at the caret. The order is
PROBLEMS, CHARACTER, ENTRY, FILE, then POSITION.

- **What it is** - the header names the word at the caret and *Line 4 of 120 · Column 12*.
- **CHARACTER** - the character at the caret with its code (`U+00A0`), Unicode name (*NO-BREAK
  SPACE*) and kind, marked when it is invisible or easily mistaken; a selection's characters, words
  and lines; a **value** recognised at the caret with what to do with it: a web address or e-mail
  address (open), a file path (open the file or folder, or *no such file*), an ISIN or LEI (check
  digit checked, look it up online), an IBAN, BIC, UUID, date (*no date* for 2024-02-30), number or
  colour code (with a swatch).
- **ENTRY** - in a `.properties`, `.ini` / `.conf` / `.cfg` or `.env` file the entry of the line:
  key and value, both editable (a properties value is shown with its escapes resolved and written
  back escaped), its `[section]`, and the other entries with the same key. Log files have a pane of
  their own - see [Log Files](#log-files).

- **FILE** - encoding (and BOM), line endings (mixed ones counted), indentation, lines, words and
  characters, the longest line, whether the file ends with a line break, hidden characters. The
  **ACTIONS** fix what they find, each as one undo step: line endings to LF or CRLF, spaces at line
  ends removed, invisible characters replaced, tabs ↔ spaces, a final line break added. **Open as
  YAML / XML / JSON** opens a text whose content is that format with the matching support. In an
  ini file its sections.
- **PROBLEMS** - checked while typing (source *Text*): invisible characters (no-break and
  zero-width spaces, control characters, a byte order mark inside the text), mixed line endings,
  mixed indentation, keys set twice, identifiers with a wrong check digit, dates that do not exist.
  `text.liveCheck=false` switches the check off.

## Log Files {#log-files}

For a log (`.log`, `.log.1`, `.out`) the pane shows the entry the caret's line belongs to - its
first line and the lines after it up to the next entry, so a stack trace belongs to its entry. The
order is PROBLEMS, ENTRY, EXCEPTION, RELATED, LOG, then POSITION.

- **Formats** - Log4j / Logback (`time [thread] LEVEL logger - message`, also with the level
  first), Spring Boot, `java.util.logging` (two lines), syslog, Apache / Nginx access logs (the
  level from the status: 5xx error, 4xx warning), **JSON lines** (one JSON object per line: `ts` /
  `timestamp`, `level`, `logger`, `thread`, `msg` / `message` and every other field), and any line
  starting with a time stamp.
- **ENTRY** - time, level, thread, logger, message, the further fields, and the lines the entry
  spans. The header names level and logger, with the time.
- **EXCEPTION** - a Java exception in the entry: type and message, the *Caused by* chain and the
  root cause.
- **RELATED** - the stack frames of the application (library frames such as `java.`, `org.springframework.`
  are counted only): each opens its source file at the line when the file is in the project's
  folders or next to the log's folder (indexed in the background the first time), else the frame's
  line in the log; the entries with the same id (`req=`, `traceId`, `requestId`, UUIDs …); the entry
  before and after in the same thread; the time since the entry before and since the start; a
  duration in the message (`1520 ms`, `3.2 s`), marked *slow* from one second.
- **LOG** - entries, per level, period, the longest pause, the most frequent loggers and threads,
  lines before the first entry; **GO TO** previous / next error, next warning, and the most frequent
  errors - grouped with their numbers and ids left out (`3× Request failed req=<…> in <n> ms`).
- **PROBLEMS** - every ERROR / FATAL entry is listed as an error, every WARN entry as a warning
  (source *Log*); the rule is the grouped message, so **Group by rule** in the PROBLEMS panel gathers
  the same error, and a click goes to it. `log.liveCheck=false` switches the list off.

## More XSD editing in the inspector {#inspector-xsd-properties}

When an XSD file is open, the **Properties** inspector (Ctrl+Shift+P) shows the selected schema
node. In addition to name, type, cardinality, facets, and constraints, you can now:

- **Pick the type from a list** - The **Type** field opens a dropdown of the schema's own
  simple and complex types and all XSD built-in datatypes, each explained in a side pane as you
  move through the list. See [Choosing a type with the type picker](#type-picker).
- **Edit the node's `xs:appinfo`** - The machine-readable metadata attached to the node.
  Structured fields cover `@since`, `@version`, `@see`, `@deprecated`, a **Markdown** choice
  (*Not set* / *Markdown* / *Plain text*, written as `@markdown`) and the node's **example
  values**. Everything the fields do not cover - other tags and custom XML inside the appinfo -
  is preserved untouched. See [Adding Technical Notes to Your
  Schema](../guides/design-schemas/documentation.md#adding-technical-notes-to-your-schema).
- **Edit multi-language `xs:documentation`** - One row per language. Use **Add language** to add
  a translation and the **✕** button to remove one.
- **Edit comments** - Select an XSD comment in the tree to edit its text. To add a new comment,
  use **Add Comment…** in a node's right-click context menu.
- **Delete a constraint** - In the **CONSTRAINTS** section, select a `key`, `keyref`, `unique`,
  or `assert` constraint and click **Delete constraint** to remove it.
- **See where a component is used** - the **USED IN** section lists every
  reference to a global type, element or group; click one to select the referring node.
