---
description: FreeXmlToolkit compared with Oxygen XML Editor, XMLSpy and Liquid Studio - feature by feature, with sources.
---

# Comparison with Other XML Editors

This page compares the features of FreeXmlToolkit with three other XML editors, so you can
check whether it covers what you need. It lists facts only and shows where the other editors
offer more.

**As of December 2026** (FreeXmlToolkit 3.12.0; the other products as read in November 2026). Compared versions:

| Product | Version | Publisher |
|---------|---------|-----------|
| FreeXmlToolkit | 3.12.0 (December 2026) | Karl Kauc (open source) |
| Oxygen XML Editor | 28.1 (March 2026) | Syncro Soft SRL |
| Altova XMLSpy | 2027 (October 2026) | Altova GmbH |
| Liquid Studio | 21 | Liquid Technologies Ltd |

The information about the other products comes from their publishers' websites and manuals
(see [Sources](#sources)). Products change. If you find an error or an outdated entry,
please [open an issue](https://github.com/karlkauc/FreeXmlToolkit/issues) and it will be corrected.

**Legend:**

- **✓** supported
- **◐** partly supported (see the note in the cell)
- **✗** not supported
- **–** not found in the publisher's documentation at the time of writing (this does not mean
  the feature is missing)

## License and Platforms

| | FreeXmlToolkit | Oxygen XML Editor | XMLSpy | Liquid Studio |
|---|---|---|---|---|
| License | Free, open source (Apache 2.0) | Commercial: perpetual or subscription ([prices](https://www.oxygenxml.com/buy.html)) | Commercial ([prices](https://shop.altova.com/XMLSpy)) | Free Community Edition; commercial editions, perpetual or subscription ([prices](https://www.liquid-technologies.com/shop)) |
| Windows | ✓ | ✓ | ✓ | ✓ |
| macOS | ✓ | ✓ | ◐ via Parallels, according to the publisher | – |
| Linux | ✓ | ✓ | – | – |

## XML Editing

| | FreeXmlToolkit | Oxygen XML Editor | XMLSpy | Liquid Studio |
|---|---|---|---|---|
| Schema-aware auto-completion | ✓ | ✓ | ✓ | ✓ |
| Grid / table view | ✓ | ✓ | ✓ | ✓ |
| Large files | ◐ viewer for files of any size that edits one part of up to 20 MB at a time; the editor itself is limited by memory | ✓ special loading modes for large and huge files | ✓ optimized for very large files | ✓ Large File Editor for files larger than memory (also in the free Community Edition) |

## Schemas and Validation

| | FreeXmlToolkit | Oxygen XML Editor | XMLSpy | Liquid Studio |
|---|---|---|---|---|
| Graphical XSD editor | ✓ | ✓ | ✓ | ✓ |
| XSD 1.1 | ✓ | ✓ | ✓ | ✓ |
| DTD validation | ✓ | ✓ | ✓ | ◐ DTD editor that checks the DTD itself |
| RELAX NG validation | ✓ | ✓ | – | ◐ text editor |
| Schematron validation | ✓ ISO Schematron up to the 2025 edition, phases | ✓ | – | ◐ text editor |
| Schematron Quick Fixes (SQF) | ✓ | ✓ | – | – |
| Sample XML from a schema | ✓ | ✓ | ✓ | ✓ |
| Schema documentation | ✓ HTML, Word, PDF | ✓ | ✓ | ✓ HTML, PDF |

## JSON and YAML

| | FreeXmlToolkit | Oxygen XML Editor | XMLSpy | Liquid Studio |
|---|---|---|---|---|
| JSON editor | ✓ | ✓ | ✓ | ✓ |
| JSON Schema | ✓ | ✓ | ✓ | ✓ graphical editor (drafts 4, 6, 7) |
| YAML | ✓ editor, JSON Schema validation and completion, tree and grid (comments kept), schemas by file name (SchemaStore), structural compare, conversion | ✓ validation | ✓ editor, validation, grid | ◐ conversion to and from JSON |
| XML ↔ JSON conversion | ✓ | ✓ | ✓ | ✓ |

## Transformation and Debugging

| | FreeXmlToolkit | Oxygen XML Editor | XMLSpy | Liquid Studio |
|---|---|---|---|---|
| XSLT 3.0 | ✓ Saxon HE | ✓ Saxon HE / PE / EE | ✓ | ✓ Saxon HE (.NET engine for XSLT 1.0) |
| XQuery | ✓ 3.1 | ✓ | ✓ 3.1 | ◐ 1.0 |
| XSLT debugger | ✓ | ✓ | ✓ | ✓ |
| XQuery debugger | ✓ | ✓ | ✓ | ✓ |
| Profiler | ✓ XSLT, XQuery | ✓ XSLT, XQuery | ✓ XSLT, XQuery | – |
| XProc 3 | ✓ run pipelines | ✓ | – | – |
| XSpec tests | ✓ | ✓ | – | – |
| XSL-FO to PDF | ✓ Apache FOP | ✓ | ✓ | – |

## Other Tools

| | FreeXmlToolkit | Oxygen XML Editor | XMLSpy | Liquid Studio |
|---|---|---|---|---|
| Compare files (XML-aware) | ✓ | ✓ | ✓ | ✓ |
| Compare folders | ✓ | ✓ | ✓ | – |
| Three-way merge | ✓ | ✓ | ✓ | – |
| XML digital signatures | ✓ sign and verify | ✓ sign | ✓ sign and verify | – |
| XML encryption (W3C 1.1) | ✓ encrypt, decrypt, inspect | – | – | – |
| Projects / transformation scenarios | ✓ | ✓ | ✓ | ◐ projects |
| Command line | ✓ included (`fxt-cli`, also an MCP server for AI agents) | ◐ separate product (Oxygen Scripting) | ◐ separate product (RaptorXML Server) for automation | ◐ documentation generator; Data Mapper generates command-line programs |
| Plugin / extension API | ✓ Java plugins | ✓ | ◐ scripting, OLE / ActiveX | – |

## AI

| | FreeXmlToolkit | Oxygen XML Editor | XMLSpy | Liquid Studio |
|---|---|---|---|---|
| AI assistant | ✓ included, off by default | ◐ separate add-on (Oxygen AI Positron, subscription) | ◐ separate subscription (Altova AI) | – |
| Explain / fix validation problems | ✓ | ✓ AI Positron Fix in the quick fixes | – | – |
| Natural language → XPath / XQuery | ✓ | ◐ through the assistant's chat and code actions | ◐ chat about the open file | – |
| Generate an XSLT stylesheet | ✓ from a target sample | ◐ through the assistant's chat and code actions | ◐ chat about the open file | – |
| Model of your choice (OpenAI-compatible, Anthropic) | ✓ | ◐ Enterprise edition of the add-on | ✗ Altova's hosted service | – |
| Local models (Ollama, LM Studio) | ✓ | ◐ through an OpenAI-compatible connection, according to the publisher's forum | – | – |
| AI answers checked by the application before you see them | ✓ compiled, run and validated, repaired up to three times | – | – | – |
| MCP server for AI agents (Claude Code, Cursor, …) | ✓ `fxt-cli mcp`, read-only, sandboxed | ◐ in the add-on and, experimental, in the Enterprise edition | – | – |
| Administrators can switch AI off | ✓ policy `ai.allowed`, `ai.mcp.allowed` | – | – | – |

FreeXmlToolkit's [AI assistant](../guides/ai-assistant.md) works with a model you choose — on your computer (Ollama, LM
Studio) or a service you have an account with — and needs no subscription. Data levels and a request preview
control what leaves your computer, and nothing is applied without you. `fxt-cli mcp` gives an AI agent of your
choice the validation, XSLT/XQuery, XSpec and schema tools over the Model Context Protocol, restricted to the
folders you name. See [MCP Server](../automate/mcp-server.md).

## Where the Others Offer More

FreeXmlToolkit focuses on XML, XSD, XSLT and XQuery development. It edits DTD and RELAX NG
schemas as text only (with validation and auto-completion for documents that use them), and it
edits files larger than its memory limit only one part at a time (the [Large File Viewer](../guides/edit-xml/large-files.md)
edits a window of up to 20 MB in place). The other products cover areas that FreeXmlToolkit does not:

- **Oxygen XML Editor:**
    - authoring and publishing for DITA, DocBook and TEI;
    - a visual (CSS-based) author mode with change tracking;
    - connections to XML databases, content management systems and WebDAV;
    - an Eclipse plugin and a web-based editor (separate product);
    - an AI assistant (paid add-on).
- **XMLSpy:**
    - database connections;
    - code generation for Java, C# and C++;
    - a WSDL editor and a SOAP client;
    - an XBRL taxonomy editor;
    - Authentic view;
    - charts from XML data;
    - Visual Studio and Eclipse integration;
    - an AI chat (separate subscription).

- **Liquid Studio:**
    - a Data Mapper (XML, JSON, databases, EDI, CSV and web services; generates XSLT or C#);
    - code generation from schemas for C#, VB.NET, C++ and Java;
    - a WSDL editor and a web service test client (REST, SOAP, OpenAPI);
    - a graphical JSON Schema editor;
    - Visual Studio integration;
    - a Large File Editor that also edits files larger than memory.

## Sources

Publishers' pages, read in November 2026:

- **Oxygen XML Editor:**
    - [Product overview](https://www.oxygenxml.com/xml_editor.html)
    - [Feature matrix](https://www.oxygenxml.com/xml_editor/feature_matrix.html)
    - [What's new](https://www.oxygenxml.com/xml_editor/whats_new.html)
    - [Download and system requirements](https://www.oxygenxml.com/xml_editor/download_oxygenxml_editor.html)
    - [User guide](https://www.oxygenxml.com/doc/ug-editor/), including the pages on [debugging](https://www.oxygenxml.com/doc/ug-editor/topics/debugging.html), [profiling](https://www.oxygenxml.com/doc/ug-editor/topics/performance-profiling.html), [XSpec](https://www.oxygenxml.com/doc/ug-editor/topics/schematron-unit-test-xspec.html), [SQF](https://www.oxygenxml.com/doc/ug-editor/topics/editing-schematron-quick-fixes.html) and [large documents](https://www.oxygenxml.com/doc/ug-editor/topics/editing-large-documents.html)
    - Feature pages: [XSD diagram](https://www.oxygenxml.com/xml_editor/xml_schema_diagram_editor.html), [XSD 1.1](https://www.oxygenxml.com/xml_editor/xml_schema_1_1_support.html), [YAML](https://www.oxygenxml.com/xml_editor/yaml_validation.html), [JSON converter](https://www.oxygenxml.com/xml_editor/json_converter.html), [signatures](https://www.oxygenxml.com/xml_editor/xml_signature.html), [change tracking](https://www.oxygenxml.com/xml_editor/wysiwyg_xml_editor_review_change_tracking.html)
    - AI: [AI Positron Enterprise](https://www.oxygenxml.com/doc/ug-addons/topics/ai_positron_enterprise.html), [MCP preferences](https://www.oxygenxml.com/doc/ug-positron-desktop/ai/model_context_protocol_preferences.html), [forum: Ollama](https://www.oxygenxml.com/forum/post75125.html)
    - [Shop](https://www.oxygenxml.com/buy.html)
- **XMLSpy:**
    - [Product overview](https://www.altova.com/xmlspy-xml-editor)
    - [Edition comparison](https://www.altova.com/xmlspy-xml-editor/editions)
    - [What's new](https://www.altova.com/xmlspy-xml-editor/whatsnew)
    - [Download](https://www.altova.com/xmlspy-xml-editor/download)
    - [XSLT debugger](https://www.altova.com/xmlspy-xml-editor/xslt-debugger)
    - [Manual](https://www.altova.com/manual/XMLSpy/spyenterprise/)
    - AI: [Altova AI for XML development](https://www.altova.com/xmlspy-xml-editor/ai), [announcement of the Altova AI subscription](https://www.altova.com/blog/2026/05/new-altova-ai-smart-assistance-for-xmlspy-mapforce-and-databasespy)
- **Liquid Studio:**
    - [Home page](https://www.liquid-technologies.com/)
    - [Product overview](https://www.liquid-technologies.com/xml-studio)
    - [Edition comparison](https://www.liquid-technologies.com/xml-studio-editions)
    - [Community Edition](https://www.liquid-technologies.com/liquid-community-edition)
    - [What's new](https://www.liquid-technologies.com/new-features)
    - [XSLT debugger](https://www.liquid-technologies.com/xslt-debugger)
    - [Large File Editor](https://www.liquid-technologies.com/large-file-editor)
    - [Shop](https://www.liquid-technologies.com/shop)

FreeXmlToolkit: this documentation and the
[source code](https://github.com/karlkauc/FreeXmlToolkit).

## Trademarks

Oxygen and Oxygen XML Editor are trademarks of Syncro Soft SRL. Altova and XMLSpy are trademarks of
Altova GmbH. Liquid Studio and Liquid XML are products of Liquid Technologies Limited. All other product names are
trademarks or registered trademarks of their respective owners. They are used here only to
identify the products. FreeXmlToolkit is not affiliated with, endorsed by or sponsored by any of
these companies.
