# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

> **Detailed technical references are in `.claude/rules/`:**
> - `architecture.md` - Application layers, V2 data flow, controllers, threading, observable pattern
> - `domain.md` - the 38 XsdNode types, circular-reference warning
> - `quick-reference.md` - Build commands, command template, icons, FXML rules, testing, gotchas
> - `xsd-editor-v2-details.md` - Type Editor, CommandManager, XsdEditorContext, facets, serialization, package structure
> - `ai-integration.md` - AI tool layer / MCP server invariants and the tests that pin them

## Build Commands

```bash
./gradlew run                    # Run the application
./gradlew run -Pheap=12g         # Run with a larger max heap (-Xmx)
./gradlew test                   # Run all tests
./gradlew clean build            # Clean and build
./gradlew test --tests "ClassName.methodName"  # Single test
./gradlew createAllExecutables   # All native packages
./gradlew dependencyUpdates      # Check for dependency updates
./gradlew runCli --args="validate src/test/resources"   # Command line (fxt-cli)
```

**Build Details:** Java 25 with preview features, JavaFX 25 (bundled in Liberica Full JDK), Gradle 9.x with Kotlin DSL.

## Release Checklist

For version bumping, `VersionUtil` resolution, and the release/tag workflow (including
the tag-pinning gotcha), invoke the **`release` skill** (`.claude/skills/release/SKILL.md`).

## Feature notes (loaded on demand)

Feature-specific notes live in `.claude/rules/` and load when files they cover are touched. Read the file
first when a task concerns the topic but no matching file is open yet:

- Compare, Merge, Conversion → `.claude/rules/compare-merge-convert.md`
- Language Versions (Standards, expert mode) → `.claude/rules/standards-versions.md`
- External XSL-FO Processors → `.claude/rules/fo-processors.md`
- External XSLT Processors → `.claude/rules/xslt-processors.md`
- XML Signatures and Encryption → `.claude/rules/sign-encrypt.md`
- Appearance (theme mode, accent colour) → `.claude/rules/appearance.md`
- View Export (PNG / SVG / PDF / clipboard) → `.claude/rules/view-export.md`
- Large File Viewer → `.claude/rules/large-files.md`
- Projects → `.claude/rules/projects.md`
- Online identifier lookup (GLEIF, ESMA FIRDS, OpenFIGI) → `.claude/rules/identifier-lookup.md`
- Problems: categories, subjects, grouping → `.claude/rules/problems.md`
- Line bookmarks → `.claude/rules/bookmarks.md`
- Split editor (editor groups), XSLT Workbench → `.claude/rules/editor-groups.md`
- After an export → `.claude/rules/export-result.md`
- Progress of long jobs → `.claude/rules/progress.md`
- Startup cache (AOT cache `fxt.aot`, training in the build, JAR times) → `.claude/rules/startup-cache.md`
- Error messages and error telemetry → `.claude/rules/error-handling.md`
- XSLT as blocks (Graphic view of stylesheets) → `.claude/rules/xslt-blocks.md`
- Plugins → `.claude/rules/plugins.md`
- AI and MCP → `.claude/rules/ai-mcp.md`
- Website (www.freexmltoolkit.org) → `.claude/rules/website.md`
- Tutorial videos → `.claude/rules/videos.md`
- XSLT/XQuery/Schematron debugger → `.claude/rules/xslt-debugger.md`; auto-update → `.claude/rules/auto-update.md`;
  XSD editor internals → `.claude/rules/xsd-editor-v2-details.md`; AI/MCP invariants and their tests →
  `.claude/rules/ai-integration.md`

## Application Entry Point

**Main Class:** `org.fxt.freexmltoolkit.FxtGui` — extends `javafx.application.Application`, loads `/pages/tab_unified_shell.fxml` (→ `UnifiedShellController` → `UnifiedShellView`), initializes logging, fonts, CSS hot-reloading, platform icons, and `ShellBootstrap` startup tasks.
The main class on every platform (jpackage `--main-class`, jar manifest, `./gradlew run`) is `FxtLauncher` (no
`Application` subclass): for an `Application` main class the Java launcher starts the toolkit *before* `main`, so
`prism.order` (rendering setting, software fallback) set in `FxtGui.main` came too late on Windows/Linux, and on
macOS AppKit hands Finder's open-document event to Glass at once. JavaFX 25's Glass answers `application:openURLs:` only for an embedded AWT (never `notifyOpenFiles`),
so `FxtGui.main` replaces that method first via `app/MacGlassOpenUrls` (JNA, Objective-C runtime; file URLs →
`StartupFileOpener`); `MacOpenFilesHandler` covers JavaFX versions that still call `application:openFiles:`.
`MacGlassOpenUrlsTest` sends the event to Glass on macOS. A local ad-hoc build launched from Finder first shows a
Gatekeeper dialog — test file opening with `open file.xml` or a signed build.

## Command Line (fxt-cli)

`org.fxt.freexmltoolkit.cli.FxtCli` (picocli): `validate`, `transform`, `query` (XPath/XQuery/JSONPath via `TransformRunner`, exit like grep), `xsd-doc`, `xspec`, `scenario`, `compare`, `merge`, `convert`, `fop`, `findatex` (`plugins/findatex/FinDatExRunner`). The
subcommands only parse options and call the UI-free runners in `controls/shell/editor/`
(`ValidationRunner`, `TransformRunner`, `XProcRunner`, `DocumentationRunner`, `FopRunner`) — put
new logic there so the shell and the CLI share it. Logs go to stderr (`log4j2-cli.xml`), stdout is
for results; no telemetry. Exit codes in `cli/ExitCodes`. Packaged as a second jpackage launcher
(`--add-launcher fxt-cli=…`, properties written in `createJPackageTask`). User docs:
`docs/automate/command-line.md`; tests: `FxtCliTest`. Every subcommand has `mixinStandardHelpOptions`, a one-line
`header` and examples as `footer`; `cli/CliHelp` sets the shared help layout. `xsd-doc` maps its options onto
`DocumentationOptions` and runs `DocumentationRunner.generate` — the same path as the Documentation page
(`DocumentationView.toRunnerOptions`). Options on by default are declared as `--no-NAME`, `negatable`
(picocli inverts the positive form of a default-true option).

## Administrator Policy

`service/AdminPolicy` reads machine-wide `policy.properties` (locked) and `defaults.properties`
(`%ProgramData%\FreeXmlToolkit`, `/Library/Application Support/FreeXmlToolkit`, `/etc/freexmltoolkit`,
or `-Dfxt.policy.file` / `FXT_POLICY_FILE`); installed first thing in `FxtGui.main` / `FxtCli.main`
(`fxt.*` keys become system properties). `PropertiesServiceImpl` keeps the user's values in an
overlay (`AdminPolicy.PolicyProperties`), `loadProperties()` returns `AdminPolicy.effective(...)`
(a plain copy that survives `putAll`), `saveProperties` stores only `userValues(...)` — locked values
never reach the user's file. `update.allowed=false` disables update check/menu/install. Settings
page: new controls must be added to `SettingsPanel.policyKeys()`, and disable bindings go through
`bindDisable(...)`. Docs: `docs/administer/policies.md`.

## Architecture Overview

**The UI is the Unified Shell** (`controls/shell/`, VS-Code-style): an Activity Bar switches the left side panel (Explorer, Search, Favorites, Validation, Transform, Schema, Schema Library, PDF/FOP, Signature, FundsXML, Settings; Help is the menu bar's Help menu, also behind the header's ? button and F1). Settings, Schema Library and Signature are pages in the main area — their side panel is a `PageNavigator` listing the page's sections; the center is one `EditorHost` with file tabs and per-document view modes (Text / Tree / Graphic); right is the Properties Inspector. There is **no** per-tool tab/controller architecture anymore — `controller/` only contains `UnifiedShellController`.

**Pattern:** The shell **chrome** (root layout, header bar, editor toolbar, status bar, work-area skeleton) lives in `pages/shell.fxml` and is loaded by `UnifiedShellView` via the `fx:root` pattern (`loader.setRoot(this)/setController(this)`), so it is editable in Scene Builder. `UnifiedShellView.initialize()` wires the dynamic, `EditorHost`-dependent custom controls (ActivityBar, Inspector, side panels, Query Console, view switch) into the FXML `fx:id` placeholders — those can't live in FXML because they need constructor args. The XSD Editor V2 model layer (`controls/v2/`) uses MVVM with Command Pattern and backs the shell's structured views.

**Layout lives in FXML, behaviour in Java.** Side panels, main-area pages, dialogs and the
Inspector follow the same `fx:root` pattern: the class loads `pages/{panels,views,dialogs,inspector}/<ClassName>.fxml`
in its constructor via `FxmlViews.load(this, …)` (dialog content: `FxmlViews.loadContent(this, …)`)
and is its own controller, so constructor signatures stay unchanged. Static structure, texts, icons
and `id`s go into the FXML; cell factories, bindings and data-driven lists stay in code. Recurring
building blocks are FXML tags (`SidePanelHeader`, `SidePanelSection`, `PanelActionList` /
`PanelActionButton`, `SourceRow`, `SettingsCard` in `SettingsCardGrid`, `Welcome*Card`). `FxmlContractTest` checks every
FXML against its class (`@FXML` fields ↔ `fx:id`, handlers public, unique `id`s). See
`.claude/rules/quick-reference.md` → "FXML Views".

> **Scene Builder note:** this project runs on Java 25 with `--enable-preview`; Scene Builder (JDK ~21) cannot load/render the bundled custom controls (`IconifyIcon`, `EditorHost`, …), so they appear as non-rendering placeholder tags. Standard JavaFX nodes (layout, buttons, labels) edit normally. `@FXML` handlers must be `public` (non-modular jpackage build).

See `.claude/rules/architecture.md` for the shell layout, panel/class table, threading model, and observable pattern. See `.claude/rules/xsd-editor-v2-details.md` for V2 internals.

**Key Principle:** All model modifications MUST go through commands (never modify XsdNode directly from UI code). See `.claude/rules/quick-reference.md` for the wrong/right example.

## Critical Architecture Principles

1. **Model-View Separation:** XsdNode has zero UI dependencies
2. **Command Pattern for Editing:** All changes through commands
3. **Observable Properties:** PropertyChangeSupport for reactive updates
4. **Immutable IDs:** UUID-based node identification
5. **Deep Copy Support:** All nodes support duplication
6. **Test-Driven:** Comprehensive test coverage
7. **Incremental Rendering:** Only changed nodes refresh

## UI Guidelines

**IMPORTANT:** When modifying or creating UI components, ALWAYS consult **[STYLE_GUIDE.jsonc](STYLE_GUIDE.jsonc)** first!

The style guide covers: color palette, typography, icons, components, CSS classes, and usage guidelines.

### Core Principles

- Use `style-config.json` for general styling
- Modern and colorful styled UI (custom `-fxt-*` design-token theme)
- Menus and context menus should always have icons and text
- User-friendly error dialogs and alerts
- Graceful degradation on errors

### Icon Usage (Critical)

Icons are rendered by the project's own **`IconifyIcon`** control
(`org.fxt.freexmltoolkit.controls.icons.IconifyIcon`), backed by bundled
[Iconify](https://iconify.design/) SVG data — **not** Ikonli. The control is a drop-in
replacement for the old `FontIcon`: same `iconLiteral` / `iconSize` / `iconColor` attributes.

1. **Use Bootstrap Icon names** (`bi-*` prefix); browse them at https://icons.getbootstrap.com/
   (the bundled set is `src/main/resources/icons/iconify/bi.json`).
2. **Unknown icons never crash.** An unresolved literal renders a placeholder and logs a warning
   instead of throwing (the old Ikonli failure mode is gone).
3. **`IconifyIconCoverageTest` is the safety net:** it fails the build if any `bi-*` literal in
   FXML/Java is not in the bundle. Run `./gradlew test --tests "*IconifyIconCoverageTest"`.
4. **Standard sizes:** Menu items: `iconSize="16"`, Toolbar: `iconSize="20"`, Empty states: `iconSize="48"` or `iconSize="64"`
5. **Colours are roles, not hex:** menu items and panel action rows take an `ActionColor`
   (`SemanticIcon.paint(icon, ActionColor.DELETE)`, or `SemanticIcon.bind(...)` where CSS would
   override it); chrome that names a workflow (rail, panel title, primary action, toolbar group,
   status badge) takes the activity's `Workflow` family (`-fxt-wf-<id>-*` tokens, class `fxt-wf-<id>`).
   See `STYLE_GUIDE.jsonc` → `colors.workflowColors` and `controls/theme/{Workflow,ActionColor}.java`.

### Example FXML Icon Usage

Requires `<?import org.fxt.freexmltoolkit.controls.icons.IconifyIcon?>`.

```xml
<Button onAction="#handleSave">
    <graphic>
        <IconifyIcon iconLiteral="bi-save" iconSize="20"
                  iconColor="#17a2b8" styleClass="toolbar-icon-info"/>
    </graphic>
</Button>

<MenuItem text="Delete" onAction="#handleDelete">
    <graphic>
        <IconifyIcon iconLiteral="bi-trash" iconSize="16" iconColor="#dc3545"/>
    </graphic>
</MenuItem>
```

### Accessibility

`controls/shell/AccessibleNames` names controls for screen readers in every window (icon button →
tooltip's first line or inner label, input → `Label` before it). Give icon-only buttons a tooltip or
`accessibleText`. Text in the primary colour: `-fxt-primary-text`; fills behind `-fxt-on-primary`:
`-fxt-primary-fill`; warning text: `-fxt-warning-text`. `AccessibilityAuditTest` (no unnamed
controls; controls outside the tab order need an entry in `KEYBOARD_ALTERNATIVES`) and `ContrastTest`
(WCAG AA 4.5:1) guard it. Docs: `docs/reference/accessibility.md`.

### CSS Style Classes

- **Buttons:** `.btn-primary`, `.btn-success`, `.btn-danger`, `.toolbar-button`
- **Cards:** `.card`, `.action-card`, `.statistics-card`
- **Tabs:** `.primary-tab`, `.output-tab`, `.utility-tab`
- **Toolbars:** `.xsd-toolbar`, `.toolbar-icon-success`, `.toolbar-icon-danger`
- **Dialogs:** `.dialog-header-primary`, `.dialog-info-box`

## Important Development Guidelines

- **Always create unit tests** for new features
- **Always check** no existing implementation is broken
- **Comments and JavaDoc** in English
- **Refactor automatically:** Split large classes, delete unused code, avoid reflections
- **Error handling:** Comprehensive management, user-friendly alerts, graceful degradation

## Common Mistakes to Avoid

- **Dialogs:** never `new Alert/TextInputDialog/ChoiceDialog/Dialog<>` or own dialog stylesheets — use
  `DialogHelper` factories (subclasses: `DialogHelper.prepare(this)`); `controls/shell/DialogTheming`
  gives every dialog the shell look (tokens, Inter, light/dark live). `DialogCreationGuardTest` enforces it.
- **Styling:** never an inline `-fx-font-size` (size classes `fxt-text-*`, `InlineFontSizeGuardTest`); accent and
  syntax colours only as `-fxt-*` tokens, never hex; one family per inline `-fx-font-family` - details in
  `.claude/rules/appearance.md`.
- **Excel exports:** every `.xlsx` the app writes uses `service/excel/FxtExcelTheme` (slate header, zebra
  rows, no gridlines, tab colours, info sheet with title/sections, `finishTable` for freeze/filter/print) —
  no own fonts/colours/`IndexedColors`. `ExcelHouseStyleTest` checks every exporter.
- **Icons:** Use `IconifyIcon` with `bi-*` names. Unknown names no longer crash (placeholder +
  log), but `IconifyIconCoverageTest` fails the build for them — keep literals valid.
- **CSS beats `setIconColor()`:** themed CSS rules (`-fx-icon-color`) override programmatically
  *set* styleable properties on every CSS pass — `bind()` the property to keep a per-item color.
- **XSD Infinite Loops:** Child nodes can reference parent types. Always check circular references.
- **FXML Controller Methods:** All `@FXML` methods MUST be `public` (module system requirement for jpackage).
- **Stale search hits:** ignore `.claude/worktrees/*` — old git worktrees may contain outdated
  copies of the sources.

## Project-Specific Patterns

- **XSLT/XQuery:** Saxon HE 12.10 for XSLT 3.0, XPath 3.1, XQuery 3.1 (pinned by XML Calabash 3); Saxon HE 13.1 only as a downloadable external XSLT processor
- **XProc:** XML Calabash 3.1.4 for XProc 3.0 pipelines (Run Pipeline on .xpl documents)
- **XML Validation:** Xerces 2.12.2 (exist-db fork) for XSD 1.1
- **UI Framework:** JavaFX 25 with the project's own `-fxt-*` design-token CSS theme
- **Icons:** `IconifyIcon` control (bundled Iconify Bootstrap Icons SVG); graceful fallback on unknown names
- **Async Operations:** `Platform.runLater()` for UI updates from background threads
- **Background Tasks:** `FxtGui.executorService` or `ThreadPoolManager`

## Known Limitations

**Schema Support:** XSD 1.0/1.1 (full), Schematron (ISO up to the 2025 edition: `sch:group`, `sch:library`/`sch:rules`, `@severity`, `@visit-each`, schema `param`; via ph-schematron/SchXslt2 on Saxon, every query binding runs on XSLT 3.0, the binding is enforced by `SchematronCompatibilityCheck`; `service/SchematronSource` declares `xs` for schemas written for SchXslt 1; `SchematronServiceImpl.builder` is the one compiler setup, also for the debugger; phase / `sch:param` values via `SchematronOptions`, CLI `--phase` / `--param`). Conformance suite: `src/test/resources/schematron/conformance/` (one folder per case, `SPEC-COVERAGE.md` = clause status and known engine deviations; tests in `service/schematron/conformance/`). DTD and RELAX NG (.rng/.rnc): validation (Xerces DTD / Jing) and IntelliSense via a Trang-translated XSD (`service/grammar/`, `GrammarStage` in `ValidationRunner`, `EditorSchemaBinding.detectDeclaredGrammar` / `loadForIntelliSense`; policy `security.dtd.allowed`); no editor for them. OASIS XML catalogs are supported (system/public/uri/rewrite*/nextCatalog) via `SchemaLibraryService`.

**Schematron Quick Fixes (SQF):** `service/sqf/` (parser/correlator/execution engine) + `controls/shell/editor/quickfix/` (UI). Fixes are applied as formatting-preserving text-range edits (one native undo step). Not supported: external `sch:extends href`, abstract patterns for fix discovery, `$sqf:match`, `@use-for-each`. See `docs/guides/validate/schematron-quick-fixes.md`.

**XSD Editor V2:** Imported schemas are resolved **transitively** (local file, HTTP via `SchemaResourceCache`, or namespace-URL download — `NamespaceSchemaDownloader`): nested imports/includes inside imported schemas and imports declared in included files resolve too (inside a remote schema relative locations resolve against its URL, and only http(s) targets are allowed), cycle-safe with an import depth cap of 10, flattened into the root schema's imported-schema map. `xs:redefine`/`xs:override` load their file as a separate schema (`XsdSchemaReference.getReferencedSchema`, also listed in the imported-schema map, never inlined); `XsdRedefinitions` holds their semantics (which target definitions are replaced, a self-reference inside `xs:redefine` means the original) for the Graphic view, `SchemaReferenceGraph`, statistics, quality checks, `TypeLibrary`, `XsdInstanceLocator` and `SchemaFacets`; flattening and "Remove unused" still refuse such schemas, also when declared inside an included file (the node stays on the root schema, tagged as from the include, so saving leaves it there).

## Performance Requirements

- **Background Loading:** All loadable data MUST be loaded asynchronously. Never block the UI thread.
- **Lazy Loading:** Load data on-demand where possible.

## Usability Requirements

- **Preserve View State:** Expanded/collapsed nodes must remain after edits.
- **Workflow Continuity:** Multiple sequential actions without interruption.
- **All User-Facing Text in English** as source text, translated into German: texts live in
  `i18n/messages.properties` / `messages_de.properties` (`org.fxt.freexmltoolkit.i18n.I18n`; language
  chosen at start from `-Dfxt.locale`, setting `ui.language`, or the system; tests run with `fxt.locale=en`).
  FXML uses `%Layout.key` (run `scripts/i18n-extract-fxml.py` after adding texts), Java `I18n.t(key, args…)`;
  `I18nBundlesTest` requires every key in both bundles. Many Java-built texts are still plain English.

