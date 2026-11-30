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

## Application Entry Point

**Main Class:** `org.fxt.freexmltoolkit.FxtGui` — extends `javafx.application.Application`, loads `/pages/tab_unified_shell.fxml` (→ `UnifiedShellController` → `UnifiedShellView`), initializes logging, fonts, CSS hot-reloading, platform icons, and `ShellBootstrap` startup tasks.
The macOS package's jpackage `--main-class` is `FxtMacLauncher` (no `Application` subclass): for an `Application`
main class the Java launcher starts the toolkit *before* `main`, and AppKit then hands Finder's open-document event
to Glass at once. JavaFX 25's Glass answers `application:openURLs:` only for an embedded AWT (never `notifyOpenFiles`),
so `FxtGui.main` replaces that method first via `app/MacGlassOpenUrls` (JNA, Objective-C runtime; file URLs →
`StartupFileOpener`); `MacOpenFilesHandler` covers JavaFX versions that still call `application:openFiles:`.
`MacGlassOpenUrlsTest` sends the event to Glass on macOS. A local ad-hoc build launched from Finder first shows a
Gatekeeper dialog — test file opening with `open file.xml` or a signed build.

## Command Line (fxt-cli)

`org.fxt.freexmltoolkit.cli.FxtCli` (picocli): `validate`, `transform`, `query` (XPath/XQuery/JSONPath via `TransformRunner`, exit like grep), `xsd-doc`, `xspec`, `scenario`, `compare`, `merge`, `convert`, `fop`. The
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

## Compare, Merge, Conversion

UI-free services in `service/`: `XmlStructuralDiff` (XMLUnit 2; DOM built from SAX with line numbers
as user data), `FolderComparison`, `ThreeWayMerge` (diff3 on java-diff-utils, Git markers),
`DataFormatConverter` (XML ↔ JSON ↔ YAML), `XmlSpreadsheetConverterService` (XML ↔ Excel/CSV: `ConversionConfig.layout`
XPATH_LIST = one row per node, TABLE = `service/spreadsheet/RecordTableLayout` – one row per record, values as relative
paths, the rest in sheet "Other data" with `records` placeholders, record path in the "Info" sheet; an import detects the
layout from the file, a foreign table becomes `/<rootName>/<recordName>` rows; dialog `SpreadsheetConverterDialog` with
background preview via `SpreadsheetActionRunner.exportPreview/importPreview`). `XmlStructuralDiff.Options` also takes ignore XPaths (node/attribute
filters on both DOMs), XMLUnit placeholders in the LEFT/expected document (`xmlunit-placeholders`) and a
numeric tolerance (own `DifferenceEvaluator`); `Difference.similar` marks XMLUnit's SIMILAR outcomes
(moves, CDATA) — they still count for `equivalent()`. XSLT profiler: `XsltProfilingTraceListener` → `XsltProfile`
(components with total/self, call tree, lines) via `XsltTransformationEngine.profileTransformation`
(compiled with tracing on the debug processor, warm-up runs); XQuery: `profileXQuery` (user functions are the
components, root "(query body)"); UI `controls/shell/editor/debug/ProfileView` + `FlameGraph` in a tab from
`ProfileTabs` (Transform panel → Profile run, Run ▾ → Profile Query = `EditorActions.profileActiveQuery`), CLI
`transform --profile` (XSLT and XQuery). UI: `controls/diff/DiffView` (Text | XML mode,
`XmlDiffPanel`), `MergeView` + `MergeFilesDialog`, `controls/shell/editor/FolderCompareView`,
`DataConversionAction`. CLI: `compare`, `merge`, `convert`. Diff colours: `-fxt-diff-*` tokens.

## Language Versions (Standards, expert mode)

`service/standards/`: enums `XPathVersion` / `XQueryVersion` / `XsltVersion` / `XsdVersionMode` / `XmlVersionMode` /
`SchematronBinding` (`StandardVersion`: `label`, `cliValue`, `isDefault`, `parse`), `StandardsProfile` (nullable
components, `overlay`, `resolve(global, project, tool, cli)`, `LATEST` = today's behaviour), `StandardsSettings`
(`standards.expertMode` off → always `LATEST`; defaults `standards.xpath|xquery|xslt|xsd|xml|schematronBinding`; per-tool
choice `standards.tool.<tool>.<component>`). Engines: XPath 2.0/3.0 = Saxon `setLanguageVersion` (real level +
function library), XPath 1.0 = JDK `Xpath10Engine` (`XPathFactory.newDefaultInstance`), XSLT 1.0 = JDK `Xslt10Engine`
(XSLTC, secure, `file:` resolver, optional roots), XSLT 2.0 = `XsltCompatibilityCheck` then Saxon, XQuery 1.0/3.0 =
`XQueryCompatibilityCheck` (Saxon `XQueryParser` subclass pinned to level 10/30 + construct scan + `FunctionCatalog`
from `Configuration.getXPathFunctionSet(level)`) then Saxon; issues = `CompatibilityIssue`, error code `FXT-COMPAT`.
Validation: `ValidationStandards` → `ValidationRunner.runWithReport(…, standards)` (`XmlVersionCheck`, Xerces
`validateText(…, XsdVersionMode)`, Schematron binding parameter + `SchematronCompatibilityCheck`), `LargeFileValidation`.
Entry points take a version overload (`TransformRunner.xpath/xquery/xsltTransformResult/xsltTransformSandboxed`,
`XPathMatchLocator.XPathQuery.version`, `SandboxedQuery.run(…, version)`). UI (`controls/shell/editor/standards/`):
`StandardsUi` (observable expert mode), `VersionChoice` (per-tool picker, "Default (…)" = no choice), Settings card
`StandardsSettingsControls`. Projects: `SchemaBinding.xsdVersion/xmlVersion/schematronBinding`, `Scenario.languageVersion`,
`FxtProject.standardsFor`. CLI `--lang-version` (query, transform), `--xsd-version/--xml-version/--schematron-binding`
(validate) — the CLI ignores GUI settings. MCP args `xpath_version`, `xquery_version`, `xslt_version`, `xsd_version`,
`xml_version`, `schematron_binding`. Docs: `docs/reference/standards-versions.md`.

## External XSL-FO Processors

`service/fo/`: `FoProcessorConfig` (program + argument template, preset `FoProcessorPreset` APACHE_FOP /
ANTENNA_HOUSE / XEP / CUSTOM), `ArgumentTemplate` (`${fo} ${pdf} ${xml} ${xsl} ${baseDir} ${title} ${author}
${subject} ${pdfa}`, optional groups `[ … ]`, no shell), `ExternalFoRenderer` (FO temp file in the stylesheet's
folder, exit 0 + written output = success, timeout kills descendants, output → `FopEvent` via `OutputLineParser`),
`FoProcessorStore` (settings `fop.processors` JSON, `fop.processor.default` / `.last`, id `builtin`; policy
`fop.external.allowed`). Only the render stage is external — `FopRunner.render` picks it from
`PdfOptions.processor` (`RenderContext` = xml/xsl/fo paths). UI: Settings card `FoProcessorsSettings` +
`FoProcessorDialog` (Test renders `resources/fo/processor-test.fo`), FopPanel processor combo; CLI
`fop --processor / --list-processors`; `Scenario.processor` (a name, never a command line). Tests start
`FakeFoProcessor` with the running JVM (`FakeProcessors`). Docs: `docs/guides/publish-pdf.md`.

## External XSLT Processors

`service/xsltproc/`: `XsltProcessorConfig` (program + argument template `${xml} ${xsl} ${out} ${baseDir} ${params}` +
parameter template `{name}`/`{value}`, preset `XsltProcessorPreset` SAXON (java -cp jar) / XSLTPROC / RAPTORXML /
CUSTOM), `XsltProcessorStore` (`xslt.processors` JSON, `xslt.processor.default` / `.last`, id `builtin` = Saxon HE;
policy `xslt.external.allowed`), `ExternalXsltRunner` (unsaved texts → hidden temp files next to the originals, result
file → `XsltTransformationResult`, encoding from BOM/declaration), `XsltOutputParser` (Saxon / xsltproc / RaptorXML
error line, code, phase; other lines = messages). Shared with the FO processors: `service/external/CommandTemplate`
(list placeholders, parameter templates) and `ExternalProcess` (no shell, time limit kills the tree). Switch:
`TransformRunner.xsltTransformResult(…, XsltVersion, XsltProcessorConfig)` (`null` = Saxon HE). UI: Settings card
`XsltProcessorsSettings` + `XsltProcessorDialog` (Test = `resources/xslt/processor-test.*`), `XsltProcessorChoice`
(Transform panel - remembered, also `EditorActions`; FopPanel "XSLT processor"; `BatchTransformView`). Users:
`ScenarioRunner` (`Scenario.xsltProcessor`, never a command line), `FopRunner.PdfOptions.xsltProcessor` →
`FOPService.transformToFo`, `BatchTransformRunner`, CLI `transform --processor / --list-processors`,
`fop --xslt-processor`. Live preview, profiler, trace, debugger, XSpec, XProc and AI tools stay on Saxon HE. Tests
start `FakeXsltProcessor` with the running JVM (`ExternalXsltRunnerTest.fake`); `RealXsltProcessorsTest` runs the
Saxon preset with Saxon HE, Saxon HE 13 and xsltproc when installed. Docs: `docs/guides/transform-query/external-processors.md`.
Saxon HE 13: the bundled Saxon stays 12.10 (XML Calabash is built against it; one Saxon per JVM), so the newer one
is an external processor — `SaxonInstaller` (Saxon-HE 13.1 + xmlresolver 6.1.0 from Maven Central via
`ConnectionService`, SHA-256 pinned in the class, `~/.freeXmlToolkit/saxon/<version>/`, temp file + move) →
preset `SAXON_HE`; the Java presets run `JavaRuntime.executable()` (`${java.home}/bin/java`) before the PATH
(`XsltProcessorPreset.findProgram`). The jlink runtime keeps `bin/java` (no `--strip-native-commands`, other
programs deleted). Settings card button "Add Saxon HE 13.1" (`onAddSaxon`, hooks `setDownloadHooks`). Tests get
the jars from the Gradle configuration `saxon13` (never on a class path) as `fxt.test.saxon13.classpath`; its
coordinates are read from `SaxonInstaller.ARTIFACTS` by `build.gradle.kts` (one source, invisible to Dependabot).

## XML Signatures and Encryption

`service/crypto/`: `XmlEncryptionService` (W3C XML Encryption 1.1 on Santuario `XMLCipher`: element / content /
document / binary for any number of recipients — `PublicKeyRecipient` RSA-OAEP/1_5 or ECDH-ES/X25519/X448 with
ConcatKDF/HKDF, `SymmetricRecipient` key wrap or direct data key, `PasswordRecipient` PBKDF2 `xenc11:DerivedKey`
(own code, Santuario has none); decrypt layer by layer with EncryptedKeys in KeyInfo, via RetrievalMethod or
ReferenceList; CipherReference only to a sibling file, inlined here), `XmlEncryptionAlgorithms` (URIs, `legacy`
flag), `EncryptionReport` (inspect, text/JSON), `KeyMaterial` (keystores by extension, PEM/DER certificates and
keys, symmetric key files). Policy `xmlenc.allowed`, `xmlenc.legacyAlgorithms.allowed` (`AdminPolicy`).
`SignatureService.SigningOptions` (RSA, RSA-PSS, ECDSA; digest; c14n), `KeyType` RSA/EC for new certificates.
UI: `SignatureView` (activity "Sign & Encrypt") actions ENCRYPT/DECRYPT/INSPECT, `EncryptionRecipients`,
`EncryptionActionRunner` (shared with the CLI); XML editor menu "Encrypt Element… / Decrypt…" via
`XmlEncryptionMenuHook`. CLI `sign`, `verify`, `encrypt`, `decrypt` (`--inspect`), passwords via prompt or
`*-env` (`CliSecrets`). Examples `release/examples/encryption/` (`EncryptionExamplesTest`). Docs:
`docs/guides/sign-encrypt/encryption.md`. The Decryption Transform for signatures is not supported.

## Appearance (theme mode, accent colour)

`controls/shell/ThemeManager`: `ui.theme` = `light|dark|system` (`Mode`; `applyMode` stores the mode,
`currentIsDark()` resolves `SYSTEM` via `Platform.getPreferences().getColorScheme()` and follows OS changes —
store the mode, never its resolution). `ui.accent` = preset id of `controls/theme/AccentPalette` or `#rrggbb`:
`AccentPalette.light/dark` derive the primary family (`-fxt-primary`, `-primary-text`, `-primary-fill`,
`-primary-strong`, `-bg-subtle`, `-tool-primary-*`) with WCAG adjustment; Java gets them through
`DesignTokens.setOverrides` (`ColorToken.color` = override or `defaultColor`), CSS through a `data:` "appearance"
stylesheet inserted right after `design-tokens.css` wherever that sheet is declared (`syncAppearanceSheet`, also
in `DialogTheming`, `DialogHelper.getThemeStylesheets`, popups). Accent colours in the theme sheets must be
tokens (`-fxt-primary*`), never hex. Settings → Appearance: Theme (Light/Dark/System) and Accent colour cards,
both applied at once and lockable (`policyKeys`).
Editor font: `controls/shared/EditorFont` (`editor.font.family` / `.size` (pt) / `editor.lineSpacing` /
`editor.zoom.remember`; observable `settingsProperty()`); `XmlCodeEditorV2`, `JsonCodeEditor` and every
`CodeAreaFontZoom.install` area (same number in px) follow it via weak listeners. JavaFX CSS takes ONE
`-fx-font-family` (a comma list breaks the whole inline style) — `Settings.cssFamily()` resolves the first
installed fallback. Line spacing = a per-area `data:` sheet padding `.paragraph-box` (`applyLineSpacing`).
Ctrl+wheel with "remember" → `EditorFont.zoomTo` (all editors, saved after 600 ms); without → per editor.
UI text size / font: `controls/theme/Typography` (`ui.font.size` small|normal|large|xlarge, `ui.font.family`).
JavaFX has no `rem` and `em` font sizes compound with the parent, so px are NOT converted: `Typography.css`
re-states every `-fx-font-size` / `-fx-tab-min|max-height` rule of app-theme, fxt-theme, light-theme and
unified-shell.css with the same selector, scaled (and Inter rules with the chosen family), as a `data:` sheet
right after `unified-shell.css` (`ThemeManager.typographySheet`, placed by the same `syncAppearanceSheet`;
the two generated sheets are told apart by a fixed 33-byte header → fixed base64 prefix). Normal + Inter =
no sheet. `.fxt-activity-*` (fixed 56 px rail) is not scaled. Never an inline `-fx-font-size` (Java or FXML):
labels take a size class `fxt-text-2xs|xs|sm|md|base|lg|xl|2xl` (9–18 px) or `fxt-mono-text`, plain popups
outside the shell sheets `Typography.fontSize(px)`; `InlineFontSizeGuardTest` enforces it. An inline font-family
list (`'A', 'B', monospace`) makes JavaFX drop the whole inline style — use one family or a class.
Syntax colours: every highlighter class (`tagmark/paren/anytag/attribute/avalue/comment`, `json-*`, legacy
`xml-*`) fills with a `-fxt-code-*` token (`CODE_TEXT/ELEM/ATTR/VAL/PUNCT/COMMENT/NUMBER/KEYWORD/DECL`) in every
sheet — never hex. `controls/theme/SyntaxSchemes` (schemes, `Role`, `syntax.scheme`, `syntax.color.<role>.<light|dark>`,
contrast-adjusted except the default) → merged with the accent into `DesignTokens.setOverrides` + the appearance
sheet (`ThemeManager.loadAccent`, `setSyntaxScheme` / `setSyntaxColor` / `resetSyntaxColors`); grid values follow
through the tokens.
High contrast (`ui.contrast.high`, `controls/theme/HighContrast`): raises the text tokens to 7:1 and border tokens to
4.5:1 on the current values (after accent + syntax) in `loadAccent`, plus `-fx-focus-color` in the appearance sheet.
Density (`ui.density`, `Typography.Density`), vertical room only: the typography sheet re-states top/bottom of
`-fx-padding`, `-fx-spacing`, `-fx-vgap` ×factor (heights only when roomier) and Modena's cell/menu-item paddings;
`controls/theme/DensityScaler` does the same for values set in FXML/code (`StyleOrigin.USER` only, original kept
in node properties, children/tabs/split/scroll content watched), run from `ThemeManager.syncAppearanceSheet`. The grid's `GridFont` family = the editor
font, resolved once at class load (painter caches fonts and widths).

## View Export (PNG / SVG / PDF / clipboard)

The diagram renderers draw through `controls/v2/view/render/DiagramGraphics` (mirrors `GraphicsContext`;
`FxDiagramGraphics` on screen, `SvgDiagramGraphics` writes SVG: shapes/text in user space with a `matrix`
transform, paths in device space, clips as nested `<g clip-path>`, text baseline from JavaFX metrics, bundled
Inter / JetBrains Mono optionally embedded). `XsdNodeRenderer`, `SvgIconRenderer`, `SvgPathParser`, `GridPainter`
(`view.gc`) and `FlameGraph` take it — a new drawing call goes into all three classes. Views implement
`ExportableDiagram` (`XsdGraphView`; grid via `GridCanvasView.exportable()` → `GridExport` → `GridPainter.renderExport`;
`FlameGraph`): content/visible bounds, `paintExport` in a given theme without interaction states (renderer
`setExportMode`, painter `shows(…)`), `exportFinished` repaints. `service/export/DiagramExporter`: PNG in 2048 px
tiles (one per FX pulse, off-screen canvas snapshot, pHYs DPI), SVG, PDF = SVG → FOP `PDFTranscoder` with the
bundled fonts registered for every weight 100–900 (FOP re-maps CSS weights), clipboard. UI: `ExportViewDialog`
(FXML), `ViewExport` (File → Export View…, Edit → Copy View as Image, options `export.view.*`, test hooks
`setDialogHandler` / `setFileChooser`); the views' context menus get their items from `DiagramExportMenu`
(handler registered by the shell). Docs: `docs/get-started/workspace-tour.md#export-view`.

## Large File Viewer

`service/largefile/`: `LargeFileIndex` (sparse row index, every 1024th row's offset; rows ≤ 4 KB, read
from disk on demand; UTF-8/single-byte only), `LargeXmlStructure` (byte-level scanner: children of one
element a page at a time from a `Cursor` (offset + same-name counters), byte ranges incl. `contentStart`,
sibling `index`, XPaths, fields; `pageIndex` (page cursors + total), `resolve(path)` / `pathAt(offset)` →
`Step`s with the page cursor that lists each, `firstOffsetOf(namePath)`, `forEachChild` with a value limit),
`LargeXmlWindow` (a run of consecutive children ≤ 20 MB as a document of its own: parent's start tag + the
ancestors' xmlns, `patch(edited)` strips the wrapper, refuses changed parent attributes, char refs for
unencodable chars), `LargeFilePatcher` (byte-range splice into a temp file next to it + atomic replace, refuses
when size/mtime changed), `LargeXmlStatistics` (one pass, per name path; per-parent min/max from contiguous runs,
no per-element maps), `LargeRecordExport` (CSV / SXSSF XLSX in `FxtExcelTheme`, two passes),
`LargeFileValidation` (streaming XSD/well-formedness via `XercesXmlValidationService.validateStream`). UI
`controls/shell/editor/LargeFileView` (Text | Problems | Structure | Graphic | Statistics; `ListView` over
`RowNumbers`, a list that stores nothing — a standalone `VirtualFlow` rendered no cells; jobs via
`background(label, Job, done, failed)` with one shared progress bar; `DiskStamp` polled every 2 s while focused →
changed bar + Reload) with the panes `LargeFileStructurePane` (tree + records, pages identity-keyed by `Node`,
Go to XPath / child #, export), `LargeFileWindowPane` (an `XmlGridView` over the window's `XmlEditorContext`,
undo/redo, Apply/Discard) and `LargeFileStatisticsPane`. Apply = `applyWindow`: release the index, patch,
re-index, show the same `WindowSpec` again (its start cursor stays valid: bytes before the window are
unchanged). Unapplied edits ask on window switch / reload / tab close (`confirmClose`, `setCloser`) and on exit
(`EditorFileSync.confirmExit` → `confirmDiscard`); test hook `LargeFileView.pendingAnswer`. Opened by
`EditorHost.openLargeFileViewer`, offered by `EditorFileSync` for files ≥ 50 MB / too large. `fxt-cli validate`
streams XML files ≥ 64 MB. Docs: `docs/guides/edit-xml/large-files.md`.

## Projects

`service/project/`: `FxtProject` (`.fxtproj`, JSON via Gson, paths relative to the file: folders,
`schemaBindings` glob → `schema` (XSD/DTD/RNG, JSON Schema for JSON) / `schematron` / `scenario`, each
optional and resolved per part by `assignmentFor` (first matching binding naming it; compiled globs cached),
`**/` also matching no folder, catalogs, scenarios with `${file}` input/parameters and `${name}`/`${dir}` output
via `scenarioForFile`, `filesMatching` / `validatedFiles` walk the folders) and `ProjectService` (one open
project, listeners, `project.last` reopened by `ShellBootstrap`, `project.recent` list, `reloadIfChanged`
polled every 3 s by `ShellBootstrap` and after an editor save of a `.fxtproj`, catalogs via
`SchemaLibraryService.setProjectCatalogs` — before the user's, never saved). Bindings win in
`EditorSchemaBinding.detectSchemaFor` / `detectJsonSchemaFor` (`SchemaSource.PROJECT`); the bound Schematron
is `EditorHost.getActiveSchematron`'s fallback. Scenarios run with `controls/shell/editor/ScenarioRunner`
(XSLT/XQuery/XProc by extension, PDF = XSL-FO through `FopRunner.renderFo`; `run(…, file)`, `runAll`,
`runOnce` refuses a second write of one output). Regression checks: `Scenario.expected` + optional
`CompareSettings` (→ `XmlStructuralDiff.Options`), `controls/shell/editor/ScenarioCheck` (check / checkAll /
accept, which keeps the old expected file's `${xmlunit.…}` placeholders), Transform panel Check / Differences
(`EditorHost.openScenarioDiff`, `DiffView.compareAsXml`) / Accept, File → Project → Check Scenarios
(`ProjectActions.checkScenarios`, `FxtProject.filesForScenario`), CLI `scenario --check / --accept / -r -f junit|json`
(`cli/JUnitReport`). UI: File → Project (`ProjectActions`: recent, settings,
validate, bind), `ProjectSettingsDialog` (+ `ScenarioEditDialog`, `BindSchemaDialog`; works on copies,
`applyTo`), Transform panel SCENARIO section (`ScenarioDialog`, bound scenario chosen by
`chooseBoundScenario`), Explorer (project folders as roots, `.fxtproj` opens the project, file tooltips
`projectNote`, context menu bind / run scenario / validate / settings), Validation panel `runProjectBatch`
(`ValidationRunner.batchProject`), Welcome "Projects" cards. CLI: `scenario` (`--input`), `validate --project`
(also Schematron / JSON Schema). Docs: `docs/guides/projects.md`.

## Online identifier lookup (GLEIF, ESMA FIRDS, OpenFIGI)

Shared cache `service/finance/lookup/LookupCache<R>` (memory + JSON file, codec, `Fetcher`).
LEIs, `service/finance/gleif/`: `GleifClient` (`api.gleif.org/api/v1/lei-records?filter[lei]=…`, 200 per request, ≤ 1
request/s, `ConnectionService.fetchBinary`, only valid check digits), `LeiRecord` (+ `problem()`: unknown/RETIRED/
ANNULLED… = error, LAPSED/INACTIVE = warning, PENDING = info), `LeiCache` (`~/.freeXmlToolkit/gleif/cache.json`),
`LeiScanner`, `GleifCheck`, `Gleif` (shared cache + `setCache`, `gleif.onValidation` / `gleif.hover` / `gleif.cacheHours`,
policy `gleif.allowed`, `setValidationOverride`).
ISINs, `service/finance/isin/`: `IsinLookup` (ESMA FIRDS Solr `registers.esma.europa.eu/solr/esma_registers_firds/select`,
100 ISINs per request grouped by isin + `facet.pivot=isin,status` (TERM/CANC = ended venues); the rest at OpenFIGI
`POST api.openfigi.com/v3/mapping` - 10 jobs/request and 25 requests/min without key, 100 with `X-OPENFIGI-APIKEY` via
`ConnectionService.postJson(…, headers)` (32 MB answers)), `IsinRecord` (+ `problem()`: unknown to both = warning, no EU
venue / not in FIRDS without OpenFIGI = info), `IsinScanner` (country prefix + check digit), `IsinPairs` (XML: CFI-named element with a 6-letter value, or a valid LEI
inside an `Issr`/`Issuer`/`Emittent` element ↔ the one ISIN in its nearest ≤ 3 / ≤ 5 ancestors; `cfiMatches` treats `X`
as wildcard → `IdentifierCheck` rules `ISIN-CFI` / `ISIN-ISSUER` against FIRDS), `Isin` (shared `Isin.Cache`
keyed per OpenFIGI mode (`#firds`), `~/.freeXmlToolkit/isin/cache.json`, settings `isin.onValidation` / `isin.hover` /
`isin.openfigi` (default on) / `isin.openfigi.apiKey` (encrypted, env `FXT_OPENFIGI_APIKEY`) / `isin.cacheHours`, policy
`isin.allowed`, `isin.openfigi.allowed`, CLI overrides).
Combined: `service/finance/IdentifierCheck` (LEIs + ISINs, findings with source `GLEIF` / `ISIN`, `Failure` per source,
never throws; synthetic `XMPL` identifiers - `FinancialIdentifiers.isExampleLei/isExampleIsin` - are never sent, only
counted in `Result.examples`). Users: `ValidationRunner.identifierProblems` / `toProblems` (stage at the end of `runWithReport`),
`plugins/IdentifierChecker` (control in `IndustryPanel`, `FundsXmlPanel`, `PkMeldewesenPanel`: Look up at GLEIF / Look up
online, issuer LEI link), `IdentifierDocumentCheck` (`runOnActive(host, done)` → `Outcome`; merge via
`EditorHost.publishIdentifierCheck`; a later validation of the same text keeps the online findings per source unless it
checked that source itself; "Check Identifiers Online": Tools `menu-tools-identifiers-online`, `industry-identifiers-online`,
`fundsxml-identifiers-online`, `pk-identifiers-online`), `IdentifierHover`, links of the findings (`ValidationProblem.link` from `LeiRecord`/`IsinRecord.searchUrl` in `ValidationRunner.toProblems`; FIRDS record page = Solr `id` as `docId`, `IsinRecord.firdsId`; row link + "Open at …" in `ProblemsPanel`, test hook `linkOpener`), Settings cards `GleifSettings` / `IsinSettings`,
CLI `lei`, `isin` (`--no-openfigi`), `validate --gleif --isin` (the CLI ignores the "on validation" settings). Values leave
the computer only on a click or with those settings on. Tests: `OnlineFakes` (saved answers `gleif/lei-records.json`,
`isin/firds-select.json`, `isin/openfigi-mapping.json`). Docs: `docs/industry/identifier-lookup.md`.

## Problems: categories, subjects, grouping

`ValidationProblem` carries `category` (`ProblemCategory`: groups DOCUMENT / LEI / ISIN / FMA / EXTENSION / OTHER;
`of(problem)` derives it from source, rule and severity when a source sets none) and `subject` (`ProblemSubject`: kind
ISIN / LEI / ASSET / RECORD, key, label; `ofAsset` decides by the key's form); `level()` = ERROR / WARNING / INFO
(`"info"` is a **hint**, never an error). Sources: `ValidationRunner.toProblems` (online findings: subject from
`Finding.id`, name from the records, INFO stays `info`), `ValidationRunner.fromPlugin` (`DocumentValidator.Problem`
has optional `rule`, `category` (a `ProblemCategory` name), `subjectKind/Key/Label` - `withRule/withCategory/withSubject`;
`PluginManager.ValidatorProblem.problem` carries it), `PkRuleValidator.problem` (FMA code, `ofFmaGroup`, asset key +
`row/@title` via `PkRuleCheck.Finding.asset/title`, else the VRG), `RegValidator` (rule id). `ProblemGroups.group(problems,
By.SUBJECT|RULE|CATEGORY)` → `Group` → `Kind` → occurrences (`ruleKey`: category for online findings, rule id, XSD
`cvc-` code, else message). `ProblemsPanel`: hint chip, category `MenuButton`, search (250 ms), group-by box (setting
`editor.problems.groupBy`), lazy `TreeView` (≥ 5,000 problems grouped off the FX thread; ≤ 2,000 leaves per node, then
"show in list"), focus ("show in list" → label with ✕), export (shown / all / group, hooks `exportTarget`,
`onExported`), collective fix (`service/finance/IdentifierFixes.plan` → `TextEdit`s at the CFI / issuer-LEI values of
`IsinPairs` from the FIRDS records in `Isin.cache()`; `EditorHost.replaceActiveTextEdits` = one RichTextFX multi-change
= one undo; hook `fixConfirmer`). Row menus are built when opened. Excel: `ValidationExcelExporter` (SXSSF; Summary,
Problems (split beyond the row limit), By Object, By Rule).

## Line bookmarks

`service/bookmarks/`: `Bookmark` (line, name, number 1–9, trimmed `lineText` ≤ 200, `orphaned`), `BookmarkAnchor`
(re-anchoring by line text ±50 lines, nearest wins, else orphaned), `BookmarkService` (key = absolute normalized path or
`untitled:<id>` (memory only, `renamePath` on first save, `copyPath` on Save As without numbers); numbers unique app-wide;
`shiftLines(LineShift)` - a deleted line moves the bookmark to the edit's line, duplicates merge; JSON
`~/.freeXmlToolkit/bookmarks.json`, debounced 500 ms + shutdown hook; listeners get the key, `null` = several).
Editor: `controls/shell/editor/EditorBookmarks` (per tab: gutter contributor `"bookmarks"` = `BookmarkGutter`
(MOUSE_PRESSED toggles, context menu), `LineShiftTracker` (shared with the breakpoints; `offsetToPosition`, whole-text
replacements ignored), scroll-bar markers `controls/shared/ScrollMarkerStrip` via `EditorTab.scrollMarkers`, editor
context menu "Bookmark ▸"; `textLoaded` re-anchors on open/reload, `saved` refreshes line texts, `followPath` on Save As;
test hooks `EditorHost.setBookmarkPrompts`). `QueryEditorView` has an extra gutter now (so breakpoints show on XQuery too).
Shell: Ctrl+F2 / Ctrl+Shift+F2 / F2 + Shift+F2 (only with the text editor focused) / Ctrl(+Shift)+1…9 in
`UnifiedShellView.handleShortcut`, Edit → Bookmarks submenu, activity `bookmarks` → `BookmarksPanel` (FXML). Docs:
`docs/guides/edit-xml/bookmarks.md`.

## After an export

`controls/shell/editor/ExportResult`: `saved(window, what, file)` / `savedFolder(window, what, folder, files)` - the one
confirmation after an export (dialog via `DialogHelper.createStyledAlert`: path, Open / Open Folder, Show in Folder
(`DesktopActions.open` / `reveal`), OK, "don't show again"); setting `export.confirm` (Settings → Files, policy key) off →
`ToastNotification.success(owner, text, actionText, action)` with an Open link. Call it from the UI success branch only
(never runners/exporters → the CLI never shows it); not where the result already shows (PDF preview, a tab, docs opened).
Hooks: `ExportResult.handler` (gets `Saved`), `ExportResult.desktop`; system property `fxt.suppressExportDialogs` (set by
the test task and the scratch runner) shows nothing.

## Progress of long jobs

`service/progress/`: `Progress` (UI-free, thread-safe: `message`, `progress(done, total)` (`total <= 0` = indeterminate),
`hint(Hint)` e.g. `OPENFIGI_API_KEY`, `setCancellable` for steps that cannot stop, `onCancel` for external processes,
`checkCancelled()` → unchecked `CancelledException`, `sleep` that ends on cancel, `NONE`), `ProgressParts` (parts run
side by side, messages joined with " · ", steps summed), `Durations` (last duration per step and input size class,
settings `progress.duration.*` - "last time about 12 s"). UI: `controls/shell/editor/PanelProgress` (bar, count, elapsed,
detail line, hint link, Cancel) + `PanelJobs` (per panel; `start(id, label, cancellable)` → `Job implements Progress`,
null when that id runs; display refreshed 4×/s; newest job shown with "(+N more)"; `setHintHandler` = Settings at
Network & Security, set by `UnifiedShellView`). Used by `IndustryPanel` (`background(what, ProgressJob, done)`,
`Checker.withProgress`, `ReportBuilder.withProgress`, `invoking()` for TOOLS actions), `PkMeldewesenPanel` (`start` →
`Run`), `FundsXmlPanel`, `ValidationPanel` (online stage via `ValidationRunner.withOnlineProgress`), Tools →
Check Identifiers Online (window), CLI `CliProgress` (stderr line on a terminal only). Lookups: `LookupCache.lookup(keys,
StreamingFetcher)` keeps each answer batch at once (saved ≤ every 5 s and at the end, also on failure/cancel);
`GleifClient` / `IsinLookup` report per request (OpenFIGI with time left), `IdentifierCheck.check(…, Progress)` runs
GLEIF and ISIN in parallel and reports `cancelled` / `unchecked` with the findings of what was answered.

## Plugins

`plugin/`: `FxtPlugin` (ServiceLoader, `META-INF/services/org.fxt.freexmltoolkit.plugin.FxtPlugin`) registers
through `PluginContext`: `PluginActivity` (rail button + side panel factory + visibility), `PluginMenuItem`
(Tools/Help, ids `menu-tools-<id>` / `menu-help-<id>`), `DocumentValidator` (appended in
`ValidationRunner.runWithReport`, so panel, F8 and CLI), `ElementDescriber` (`PluginManager.describe` via
`controls/v2/xmleditor/view/ElementDescriptions` → Inspector DOCUMENTATION + grid name tooltip `GridModelAdapter.describe`), startup tasks (`ShellBootstrap`), `DocumentListener`
(`EditorHost` document-loaded hook → `PluginUi.showEditorBar`), stylesheets. `PluginManager` loads built-ins and
the jars in `~/.freeXmlToolkit/plugins` (`-Dfxt.plugins.dir`, own `URLClassLoader` each; policy
`plugins.external.allowed`), skips `plugin.<id>.enabled=false`, keeps a failing plugin's contributions out.
`Activity` is a class, not an enum: built-in constants + plugin activities from `values()` (before SETTINGS),
`createSidePanel` switches on `activity.id()`. The UI side is `ShellPluginUi`. FundsXML is the reference plugin
(`controls/shell/editor/FundsXmlPlugin`; its Settings card and Welcome section are still core). Settings →
Extensions → PLUGINS lists them. Docs: `docs/industry/manage-extensions.md`.
Switched-off plugins are kept (not registered) for `FxtPlugin.recognises(content)` → `PluginManager.offersFor` → one-time
`PluginHintBar` (`plugin.<id>.hintShown`); `controls/shell/editor/DescriberHover` shows `PluginManager.describe` on tag names
in the text (≤ 2 MB, not on areas with `DescriberHover.CUSTOM_HOVER`, set by `PkCodeHover`). `IndustryPanel`: Check = F8
(`EditorHost.runValidation`, counts from `getActiveProblems`; a `Checker` publishes via `publishValidation`), optional
`withReport` (HTML, preview), `withTool`, `withOptions`, `background(…)`; `regreport/RegReportHtml` (findings by rule + field),
`regreport/GridAnnotations` (text-level `fxt-formula`/`fxt-filter` PIs).
Industry plugins (`plugins/`, off by default via `enabledByDefault()`): `iso20022` (schemas via
`PluginContext.addSchema` → Schema Library source PLUGIN, control sums, EPC SEPA rules), `ebinterface`,
`findatex` (EMT/EET/EPT/TPT V7+V8 CSV against `plugins/findatex/templates.json` from `scripts/findatex-fields.py NAME=xlsx…`; versions sharing a version field are picked by its value, `FinDatExTemplates.forVersion`; TPT mandatory fields per CIC category, `Field.isMandatoryFor`),
`xbrl` (runs the user's Arelle, `ArelleRunner`). `pkmeldewesen` (FMA pension fund reports pfq/pfa/pfe, own switch `pk.enabled` like FundsXML; `PkTaxonomy`
store `~/.freeXmlToolkit/pk-meldewesen/<version>/` + stable `_active/` schema copies, ZIP import; `PkRuleCheck` runs the
bundled `rules/pk-pfq-rules.xslt` (`resultsOnly`, `internal` = INT_* checks) → `PkLocator` lines → `PkRuleValidator`;
`PkDictionary` labels from the workbooks (`labels.json`) → `PkDescriber` / `PkCodeHover`; `PkGridSetup`, `PkSubmission`
(FMA file name, ZIP); real reports are never in the repo — fixtures are synthetic). `kagmeldewesen` (AIFMD AIF/AIFM files on ESMA XSD v1.2, `AifmdRules` = FMA Prüfregeln; 4. DeRiMV `DerimvRules` on the FMA XSD
2016, `DerimvSpreadsheet` CSV/XLSX import + export, `DerimvReport` fund table; `KagSettings` options `kag.*`, `KagGrid`,
`KagExtras` templates/snippets/favorites, `KagPanelTools`) on the shared core
`plugins/regreport/` (`RecordReader` → `RecordNode` records with lines, `RegRuleSet` + `FieldRules` builders, `RegValidator` by
root element, `FieldCatalog` JSON from `scripts/aifmd-fields.py` + `CatalogDescriber`, `BundledSchemas`; source documents
are downloaded into the gitignored `regdata/`). `esmareporting` (EMIR auth.030: `ActionMatrix` = ESMA's M/C/O/- table per
action type and level from `scripts/esma-emir-fields.py`, `EmirRules`; the C fields of EMIR/SFTR via `regreport/ConditionalRules` from `emir|sftr-conditions.json`, hand-written
from ESMA's rules text: `when`/`then` notation, choice elements → codes, `scope` = repeating block; date order
`ge|le|eq <date|field[/field]>` holds wherever the field is reported); ESMA ISO 20022 schemas shared in
`resources/plugins/regreport/esma/` with one BizData driver `esma-envelope.xsd` (`EsmaSchemas`). Shared: `IndustryPanel` (FXML), `IdentifierKind`,
`service/finance/FinancialIdentifiers` (IBAN, BIC, LEI, ISIN, AT UID), `plugin/XmlScan`. Docs: `docs/industry/index.md` (overview) + one page per plugin `docs/industry/<id>.md`; screenshots `PluginsDocScreenshotGenerator`.

## AI and MCP

Rules and invariants: `.claude/rules/ai-integration.md`; design `docs/superpowers/specs/2026-11-10-ai-integration-design.md`.
`service/ai/tool/`: `AiTool` (name, description, JSON-Schema input, `call` → `ToolResult` text + structured JSON +
error flag; a failing artefact is a result, `ToolException` only for misuse), `ToolRegistry` (sorted; `standard()` =
validate, xpath, xquery, xslt_transform, xspec_run, document_outline, schema_outline, schema_describe, sample_xml,
schematron_check, compare; each call on a virtual thread under `ToolLimits.timeout`, abandoned workers counted by
`runawayCount()` — Saxon-HE cannot be interrupted), `WorkspaceAccess` (roots as real paths, `util/RootedPaths`),
`ToolArgs` (unknown keys refused), `ToolInput` (`x_path` | `x_content`), `ToolSchemas`, `SchemaCache`.
Sandbox (`service/XsltSandbox`): a Saxon processor per run compiled with `ALLOW_EXTERNAL_FUNCTIONS` on (else no
`xsl:result-document`) and `lockDown` before running (else `system-property()` reads Java properties), result
documents in memory, reads only in the roots (+ allowed URI prefixes for bundled resources), no environment, deadline
via a trace listener (stylesheets compiled with tracing), 16 M output cap. Users: `XsltTransformationEngine.transformSandboxed`
(`TransformRunner.xsltTransformSandboxed`), `SandboxedQuery` (XPath / XQuery), `XSpecRunner.sandboxed`.
`service/ai/context/`: `SchemaSlice` (what an XSD declares at an instance path; JSON + compact text; outline, bounded
tree), `XmlOutline` (StAX, paths/counts/samples, no values with `samples=false`). `service/ai/mcp/`: `McpToolServer`
(the only place with MCP SDK / Reactor types — `AiLayeringGuardTest`; SDK 2.2.0, revisions ≤ 2025-11-25, structured
results also as JSON text), `StdoutGuard`. CLI `cli/McpCommand` (`fxt-cli mcp --root --tools --list-tools`; sets
`fxt.schema.localCopies=false`; exits after 3 runaways). Policy `ai.allowed`, `ai.mcp.allowed` (`service/ai/AiPolicy`,
`AdminPolicy`). Public surface pinned by `ToolSurfaceSnapshotTest` (`src/test/resources/ai/mcp-tools.snapshot.json`,
regenerate with `-Dfxt.ai.updateSnapshot=true`); `ToolsWriteNothingTest` calls every tool and checks no file changed.
Docs: `docs/automate/mcp-server.md`.
**AI assistant (Phase 2, off by default):** `service/ai/provider/` — `ChatProvider` (`ChatRequest`/`ChatResponse`/
`ChatMessage` with opaque `providerState` replayed unchanged, `ToolCall`, `StopReason`, `ProviderException` kinds,
`CancelToken`), `OpenAiCompatibleProvider` (Chat Completions on `ProviderHttp` over `ConnectionService`, SSE via
`SseReader`, token field per config, no `tool_choice`), `provider/anthropic/AnthropicProvider` (official SDK
`anthropic-java-core` on `ConnectionServiceHttpClient`, `maxRetries(0)`, no temperature — API 2026-10-21),
`ProviderConfig`/`ProviderPreset`/`ProviderStore` (`ai.providers`, `ai.provider.default`), `ProviderSecrets`
(`ai.provider.<id>.apiKey` encrypted via `isPasswordProperty` `.apiKey` suffix, or `apiKeyEnv`; never from policy/defaults),
`Providers.create`. `service/ai/context/`: `ContextBuilder` (`forProblem`/`forQuery`/`forStylesheet`, data in
`<document-data>`/`<schema-data>` blocks, D12 rule in the system prompt), `DataLevel` (SCHEMA/STRUCTURE/EXCERPTS),
`ContextBudget`, `Redactor`, `SchemaCache` (moved here). `service/ai/agent/`: `VerifiedGeneration` (append-only,
max 3 repairs, refusal ends), `CandidateExtractor`, verifiers `QueryVerifier` (`SandboxedQuery`, document prefixes
NOT declared — like the Query Console), `XsltVerifier` (tools xslt_transform/validate/compare), `ProblemFixVerifier`
(FixProposal JSON → `XPathMatchLocator`/`XPathReplacePlanner`/`EditPlan`, problem gone + no new + no content removed),
`InAppToolContext`. Every action is an `AiConversation` (UI: transcript replayed append-only, follow-ups from the
AI panel's field re-verified with the same extractor/verifier; `placed(text, now)` tracks a taken-over result so a
follow-up sends the user's edits as `<current-artifact>`; `ContextBuilder.forQuery/forStylesheet(…, current)` refine
what the console / Transform panel holds, `followUpMessage`; telemetry `meta.turn`). `AiSettings` (`ai.*`), `AiPolicy.remoteAllowed`. UI `controls/shell/editor/ai/`: `AiState`
(availability property the entry points bind to), `AiSettingsPane` (Settings → AI group, removed under
`ai.allowed=false`, saves at once), `AiProviderDialog`, `AiSendPreviewDialog` + `AiConsent`, `AiProposalView`
(bottom dock "AI", stale check = document identity + revision + text), `AiActions` (explain/fix from
`ProblemsPanel`/`ValidationPanel` menus, Ask AI in `QueryConsole`, Generate stylesheet in `TransformPanel`),
`GenerateStylesheetDialog`. Telemetry `UsageEvents.aiAction` (fixed values only). Eval: `./gradlew aiEval -Pai.baseUrl=…
-Pai.model=…` (`src/test/resources/ai/evals/cases.json`). Docs: `docs/guides/ai-assistant.md`.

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
- **XProc:** XML Calabash 3.1.0 for XProc 3.0 pipelines (Run Pipeline on .xpl documents)
- **XML Validation:** Xerces 2.12.2 (exist-db fork) for XSD 1.1
- **UI Framework:** JavaFX 25 with the project's own `-fxt-*` design-token CSS theme
- **Icons:** `IconifyIcon` control (bundled Iconify Bootstrap Icons SVG); graceful fallback on unknown names
- **Async Operations:** `Platform.runLater()` for UI updates from background threads
- **Background Tasks:** `FxtGui.executorService` or `ThreadPoolManager`

## Known Limitations

**Schema Support:** XSD 1.0/1.1 (full), Schematron (full, via ph-schematron/SchXslt on Saxon; schematrons without `@queryBinding` compile as xslt2). DTD and RELAX NG (.rng/.rnc): validation (Xerces DTD / Jing) and IntelliSense via a Trang-translated XSD (`service/grammar/`, `GrammarStage` in `ValidationRunner`, `EditorSchemaBinding.detectDeclaredGrammar` / `loadForIntelliSense`; policy `security.dtd.allowed`); no editor for them. OASIS XML catalogs are supported (system/public/uri/rewrite*/nextCatalog) via `SchemaLibraryService`.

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

## Website (www.freexmltoolkit.org)

The main address is `https://www.freexmltoolkit.org` (links, canonical, sitemap); the name without www
redirects there (`website/.htaccess`, `scripts/hosting/apache-freexmltoolkit.org.conf`). XML namespace URIs
`http://freexmltoolkit.org/…` are identifiers and stay as they are.

`website/` is generated: `python3 scripts/build-website.py` builds it from `website-src/<en|de>/<path>/index.html`
(title/description/nav header + `<main>`; `{{root}}` = site root, `{{home}}` = language root), with header, footer,
`<head>`, hreflang and `sitemap.xml` from the script; German pages go to `website/de/`. Screenshots come from
`docs/img` through the script's `IMAGES` map (WebP). Never edit `website/**/*.html`; `--check` fails when it is stale,
`scripts/check-website.py` checks links, both languages and the chrome. The documentation is published at
`freexmltoolkit.org/docs/` (`mkdocs.yml` `site_url`; `docs/.htaccess` relaxes the site's CSP for the MkDocs theme;
the GitHub Pages copy redirects there from `docs/overrides/main.html`). Upload: `scripts/upload-website.py --dir /www
--docs` (documentation), then without `--docs` (website); FTPS, password from `~/.netrc`; the site runs on an own Apache server since 2026-11-25: `--rsync fxtweb-upload:` (ssh alias of an rsync-only account behind `rrsync`, own key; VHost and setup in `scripts/hosting/apache-freexmltoolkit.org.conf`).
Videos page `/videos/`: `scripts/website-videos.py` copies the single films of the tutorial series (`videos/series.json`
only; the FundsXML films are not published) from `build/videos/`: MP4s into `build/website-videos-mp4/` → assets of the GitHub
pre-release `media-videos` (the web space is too small; never "latest"; the package workflow skips `media-*` tags),
WebVTT subtitles + chapters and WebP posters into `build/website-videos/` → the server's `videos/` folder via
`upload-website.py --videos`; it also writes `website-src/{en,de}/videos/index.html` (never edit those by hand). Player:
`website/assets/js/videos.js`. Steps in the script's docstring; `check-website.py` checks the side files against `build/website-videos/`.

## Tutorial videos

Generated end to end, see `videos/README.md`: `python3 scripts/make-video.py <id> --lang de|en` speaks the storyboard
`videos/<id>.json` with Piper (local, cache `~/.cache/fxt-video`), records the scenario class
`screenshots/*DocVideo` in the real application (`docVideos` task under Xvfb 1920x1080, UI language via
`fxt.locale` + `I18n.initialize`; `DocVideoRecorder` = ffmpeg x11grab, real pointer moves and clicks, keys fired in
the scene, `events.json` with scenes / clicks / keys / zoom regions) and cuts `build/videos/<id>-<lang>.mp4` with
subtitles and the upload text. The speech comes first; scenes wait for its length (`video.spoken`).

## Documentation

**Architecture:** `docs/ThreadPoolArchitecture.md`

**Features:** `docs/get-started/workspace-tour.md` (shell user guide), `docs/guides/edit-xml/auto-completion.md`, `docs/guides/edit-xml/favorites.md`, `docs/guides/edit-xml/index.md`, `docs/guides/edit-xml/grid.md`, `docs/guides/transform-query/debug.md`

**User Documentation:** `docs/index.md` (MkDocs site), `README.md`

**UI/Styling:** `STYLE_GUIDE.jsonc`
