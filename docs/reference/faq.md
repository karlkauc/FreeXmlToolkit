---
description: "Answers and troubleshooting: starting the application, large files and memory, network and proxy, schemas, settings, updates."
---

# FAQ & Troubleshooting

Answers to common questions and fixes for typical problems. If your problem is not listed,
send a report from inside the app with **Help → Report a Problem…** or open an issue on
[GitHub](https://github.com/karlkauc/FreeXmlToolkit/issues).

## General

### How does FreeXmlToolkit compare to Oxygen XML Editor, XMLSpy or Liquid Studio?

See [Comparison with Other Editors](comparison.md): a feature table with sources, including the
areas where the other editors offer more.

## Starting and Display

### Application Does Not Start (Windows)

On some Windows computers, the application may fail to start or crash immediately after launch. This is typically caused by incompatible graphics drivers.

**What to try:**

1. **Update your graphics drivers** -- Visit your GPU manufacturer's website (NVIDIA, AMD, or Intel) and install the latest driver for your graphics card.
2. **Try the portable version** -- If you used the installer (.exe or .msi), try the portable (.zip) version instead.
3. **Report the issue** -- If the problem persists, please report it on the project's GitHub Issues page with your Windows version and graphics card model.

!!! note
    FreeXmlToolkit picks a safe renderer automatically (software rendering on graphics adapters it does not recognise). You can force hardware or software rendering under **Settings → Appearance → RENDERING**; the change takes effect after a restart.

### The application takes long to start

The start picture appears at once; the time until the window shows depends mostly on two things:

- **Virus scanner:** FreeXmlToolkit consists of about 230 program files (Java libraries). A virus scanner that checks
  each of them when it is opened can add 5 to 30 seconds to a start, also after the first one (for example after
  each signature update). The Windows installer opens every file once at the end of the installation, so the first
  start does not pay for it. If starts stay slow, ask your administrator to exclude the installation folder
  (`C:\Program Files\FreeXmlToolkit`, or the folder of the portable version) from real-time scanning.
- **Startup cache:** the packages ship a cache of pre-loaded classes (`fxt.aot` next to `FreeXmlToolkit.jar`). It is
  only used while the program files are unchanged; the installer, the updates and the application itself keep it
  usable. Nothing needs to be set.

### Application Looks Blurry or Slow

If the interface appears blurry or animations are slow, your system may be using software rendering instead of hardware acceleration. Updating your graphics drivers usually resolves this.

## Large Files and Memory

### A large file does not open or the app runs out of memory

The editor keeps a document in memory several times over (text, highlighting, structured
views). Raise the limit under **Settings → Appearance → MEMORY** (**Automatic** uses half of the
installed memory) and restart the application. The [Memory and large files](settings.md#memory)
section lists how large a file each limit allows. To look at, search or copy from a file of any
size without raising the limit, open it in the [Large File Viewer](../guides/edit-xml/large-files.md).

When memory runs out anyway, FreeXmlToolkit says so in a notice at the bottom right with a **Memory settings**
link; it keeps a few megabytes in reserve for exactly this moment, so the notice and the error report still work.

If the Tree or Graphic view says the document *goes beyond a limit of the XML reader*, memory is not the cause:
an element has very many attributes or the elements are nested very deeply. The Text view and the Large File
Viewer still show the file.

## Network

### Downloads fail behind a corporate proxy (e.g. HTTP 407)

Configure the proxy under **Settings → Network & Security → HTTP PROXY**: *System proxy*
(default, includes PAC/WPAD), *Manual proxy* or *No proxy*, hosts to reach directly, and proxy
authentication (user and password, or the Windows account via NTLM/Kerberos). **Test Connection**
checks an address with the values shown. Every connection of the application uses these
settings - schema and catalog downloads, updates, FundsXML, telemetry, JSON Schema `$ref`s,
XProc and HTML previews. See [Updates and network access](../administer/updates-and-network.md#network)
for every option and [Settings](settings.md).

### Can I use FreeXmlToolkit offline?

Yes. Editing, validation against local schemas, transformations, debugging and PDF output run
locally. What goes online is optional or comes from your documents: the update check, the
anonymous telemetry, the FundsXML extension, the AI assistant when you configure a remote provider, and schemas a document or import refers to by an
`http(s)` URL that is neither cached nor mapped to a local file. [Operation without
internet](../administer/offline.md) lists every connection, how to switch it off and how to prepare
schemas for an offline machine.

### Does FreeXmlToolkit use AI? Is my data sent anywhere?

Only if you turn it on. The [AI assistant](../guides/ai-assistant.md) is **off by default**; under **Settings → AI** you
choose the model - one on your computer (Ollama, LM Studio) or a provider you have an account with
(OpenAI-compatible, Anthropic). FreeXmlToolkit has no model and no AI account of its own. The data level decides
what a request may contain (schema only, structure without values, or excerpts), **Show every request before it
is sent** lets you read each one, and prompts and answers never go into telemetry or the logs.

### Which models work with the AI assistant?

Models that are good at code and support tool calls, local or remote. Every answer is checked by the application
(compiled, run, validated) and repaired up to three times, so a small local model is useful too - see
[What to expect from which model](../guides/ai-assistant.md#what-to-expect-from-which-model).

### How do I use FreeXmlToolkit from Claude Code or another AI agent?

Register `fxt-cli mcp --root <folder>` as an MCP server in the agent. The agent then gets the validation,
XPath/XQuery, XSLT, XSpec, schema and compare tools - read-only, sandboxed and limited to the folders you name.
No AI setting in the application is needed. See [MCP Server](../automate/mcp-server.md).

### Can administrators switch the AI features off?

Yes: `ai.allowed=false` in the machine-wide `policy.properties` removes the assistant and every AI control,
`ai.mcp.allowed=false` refuses `fxt-cli mcp`. See [Administration](../administer/policies.md).

## Schemas and Validation

### My XML document is not bound to its schema

- If the document refers to a schema that was not found, a bar above it says which and why and offers
  **Locate File…** / **Download** - see [When the referenced schema is not found](../guides/validate/xsd.md#when-the-referenced-schema-is-not-found).
- Bind one by hand: click the **No XSD** indicator in the status bar or use **Schema ▾ → Set
  XSD Schema…** - see [Binding an XSD Schema](../guides/edit-xml/index.md#binding-an-xsd-schema).
- Documents without `xsi:schemaLocation` are bound through the
  [Schema Library](../guides/design-schemas/schema-library.md) (namespace mappings and XML catalogs) - its
  [troubleshooting section](../guides/design-schemas/schema-library.md#8-troubleshooting) explains why a mapping may not
  match.

### Imported schemas are not found

Imports and includes are resolved from local files, from the schema cache, via HTTP and through
the Schema Library's catalogs. When a server is unreachable, check the proxy settings above; a
stale download can be removed with **Settings → Files & Cache → TEMP & CACHE → Clear Cache
Folder** (it is fetched again when needed).

### Are DTD and RELAX NG supported?

Yes, for validation and IntelliSense: a document is checked against the DTD of its `<!DOCTYPE>` or
the RELAX NG schema of its `<?xml-model?>` (XML syntax `.rng` and compact syntax `.rnc`), or against
one you bind. There is no graphical editor or documentation generator for DTDs and RELAX NG schemas
(those are for XSD). See [Schema Support](schema-support.md#dtd-and-relax-ng).

## Settings, Logs and Privacy

### Where are my settings stored?

In `~/.freeXmlToolkit/FreeXmlToolkit.properties` in your home folder, next to the cache and
other application data. **Settings → Reset to Defaults…** restores the default values.

### Where are the log files?

In the folder `.freeXmlToolkit/logs` in your home folder (`fxt.log`, older ones packed as
`.log.gz`). **Settings → Files & Cache → LOG FILES → Open log folder** opens it; the card also
shows how many log files there are and how much space they use. Old logs are deleted
automatically (by default after 14 days or above 100 MB).

### A red notice "An internal error occurred" appeared at the bottom right

Something failed that FreeXmlToolkit did not expect - in a background task or in the code behind a click. The
notice says what happened in plain words; **Details** shows the technical details and **Send error report…**
sends them with your description to the developers (anonymously, without file names or document content). If
error reporting is on (Settings → Privacy), the error was already counted anonymously. The same error is shown
once per session and at most three notices a minute, so the notice never gets in the way of your work.

Errors with a known cause - a file that is missing, locked by another program or on a full drive, a network
problem, a document that is not well-formed - are not internal errors: the message of the action says why it
failed and what to do.

### A folder `release/examples/templates` appeared next to my XML files

Versions up to 3.5.0 created it when Windows opened a file with FreeXmlToolkit (for example after making it the
default application for `.xml`). Newer versions keep templates in `.freeXmlToolkit/templates` in your home folder
and no longer write next to your documents. You can delete the folder; if you saved templates of your own while it
existed, they are in it - copy them to `.freeXmlToolkit/templates` first.

### How do I switch off the anonymous usage statistics?

Clear **Send anonymous usage statistics** and **Send anonymous error reports** under
**Settings → Privacy → USAGE STATISTICS** and click **Save Settings**. Administrators can
disable both centrally - see [Privacy & Telemetry](../administer/privacy-telemetry.md#how-to-switch-it-off).

## Updates and Versions

### How do I update?

**Help → Check for Updates…** (on macOS in the application menu) looks for a newer version;
the update check at startup can be switched off under **Settings → Network & Security →
UPDATES**. Installations from winget, Scoop or Homebrew are updated with the package manager - see
[Installation](../get-started/install.md#updates). What happens on each platform when an
update is installed: [Updates and network access](../administer/updates-and-network.md#updates).

### The update on my Mac does not finish

Versions **before 3.5** on macOS cannot always install an update by themselves: the download works, but the new
version does not start, and the next start shows the old version again. Install the current version **once by hand** -
download the `.dmg` or `.pkg` from the [download page](https://www.freexmltoolkit.org/download/) and replace the
application in `/Applications` (your settings stay). From 3.5 on, updates install and restart by themselves. If the
new version is there but did not start, simply start it again.

### Which version am I running, and what changed?

**Help → About FreeXmlToolkit** shows the version. The [What's New](whats-new.md) page lists
the highlights of every release.

### Where did the XSD Editor / XSLT Viewer / … tabs go?

The former per-tool tabs were replaced by the single workspace window - see
[Where the former tabs went](#where-the-former-tabs-went).

### Ctrl+Shift+F no longer formats my document

Following the VS Code convention, **Ctrl+Shift+F** opens **Find in Files**; **Format Document**
is now **Shift+Alt+F**. See [Keyboard Shortcuts](keyboard-shortcuts.md).

## Where the former tabs went

The single workspace window consolidates what used to be separate sidebar tabs. The earlier
standalone editors - XSD Editor, XSD Validation, JSON Editor, XSLT Viewer, Schematron,
Schema Generator, Digital Signatures and FOP/PDF - have been **retired** and their
functionality now lives in the workspace:

| Former tab | Now in the workspace |
|------------|------------------|
| XSD Editor / Tools | Open an `.xsd`: Text/Tree/Graphic views + inspector; **Schema** activity (Type Library panel) for type editing, documentation, flatten and schema analysis |
| XSD Validation | **Validation** activity (single + batch, XSD & Schematron) |
| JSON Editor | Open a `.json` / `.jsonc` / `.json5`: Text / Tree / Graphic (grid) views + inspector; JSONPath via the Query Console; JSON Schema validation in the **Validation** activity |
| XSLT Viewer | **Transform** panel (set stylesheet, transform, preview, browser) |
| Schematron | **Validation** activity: check rules, templates, tester, builder, documentation, CSV/JSON export |
| Schema Generator | Editor toolbar **Schema ▾** → Generate XSD from XML |
| Digital Signatures | **Signature** activity (sign, validate, trust validation, certificate creation) |
| FOP / PDF | **FOP** activity (XSL-FO → PDF + preview) |
| XSLT Developer | **Transform** panel + editor: run/live transform, parameters, and the OPTIONS & TOOLS section (batch, profile, trace, debugger) — see [XSLT Developer](../guides/transform-query/run-xslt.md) |
| XML Editor | The shell's editor itself: every XML document opens with IntelliSense, Text/Tree/Graphic views and the Properties inspector |
