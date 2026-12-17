---
paths:
  - "src/**/plugin/**"
  - "src/**/plugins/**"
  - "src/**/PluginManager*"
  - "src/**/ShellPluginUi*"
  - "src/**/*HintBar*"
  - "src/**/DescriberHover*"
  - "src/**/IndustryPanel*"
  - "src/**/FundsXml*"
  - "src/**/Activity*"
  - "src/**/ValidationRunner*"
  - "src/main/resources/plugins/**"
  - "src/main/resources/META-INF/services/**"
  - "scripts/*fields*.py"
  - "scripts/findatex-*"
  - "docs/industry/**"
---

# Plugins

`plugin/`: `FxtPlugin` (ServiceLoader, `META-INF/services/org.fxt.freexmltoolkit.plugin.FxtPlugin`) registers
through `PluginContext`: `PluginActivity` (rail button + side panel factory + visibility), `PluginMenuItem`
(Tools/Help, ids `menu-tools-<id>` / `menu-help-<id>`), `DocumentValidator` (appended in
`ValidationRunner.runWithReport`, so panel, F8 and CLI), `PluginAiTool` (`addAiTool`, tools for `fxt-cli mcp`, see ai-integration.md), `ProblemAction` (`addProblemAction` → `PluginManager.problemEntries`, entries at the end of the Problems panel's row and
group menus, `ProblemsPanel.setPluginUi` from `UnifiedShellView`; PK: `PkProblemActions`), `ElementDescriber` (`PluginManager.describe` via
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
`findatex` (EMT/EET/EPT/TPT CSV, two versions each, against `plugins/findatex/templates.json` from `scripts/findatex-fields.py NAME=xlsx…` (spec xlsx: `~/webdav/findatex-validator/core/src/main/resources/spec`, never bundled); versions sharing a version field are picked by its value, `FinDatExTemplates.forVersion` (exact, else the version number via `versionNumber` - newest not above it, else oldest; no number → newest); the core CSV live check drops its guessed-kind value findings for files a plugin validator takes (`PluginManager.hasValidatorFor`: a validator accepts it or an active plugin `recognises` it - FinDatEx has no `DocumentValidator` → `CsvLint.withoutValueChecks`; `CsvLiveCheckPluginTest`); `FinDatExFile` finds the header row and matches columns by code / number / path / loose spelling (`Template.matchHeader`); `FinDatExCheck.run(file, profiles)` → `FinDatExFinding`s (rule ids as in findatex-validator: `FORMAT/n`, `PRESENCE/n`, `COND_PRESENCE/n`, `NOT_APPLICABLE/n`, `XF-…`) from `FinDatExFieldChecks`, the per-profile flags (`Field.flagFor`, CIC `appliesTo`), `FinDatExRules` (`rules.json`: when → require / absent / anyOf, EET profile gate) and `FinDatExCrossChecks` (TPT sums per portfolio); `FinDatExValidator` maps them to problems (500 cap for the list only; `columnOf` = the cell's character column via `FinDatExFile.Cell.column` → `DocumentValidator.Problem.withColumn` → `ValidationProblem.column`, so the CSV grid `CsvGridView` marks the cell, column 0 marks the row number), profiles from `FinDatExSettings` (`plugin.findatex.profiles.<TEMPLATE>`, boxes in `FinDatExProfilesPane`); `FinDatExParityTest` compares with the reference engine's findings on its samples (`src/test/resources/findatex/expected.json`, deliberate differences listed in the test); Excel: `FinDatExWorkbook` reads a workbook into the same rows (`FinDatExFile.read(path, wanted)` / `ofRows`; `toCsv` keeps row numbers) and the plugin's `SpreadsheetOpener` (`PluginContext.addSpreadsheetOpener` → button in `EditorFileSync.askBinaryFile`, `BinaryChoice.PLUGIN`) opens + checks it; `FinDatExSession` holds the panel's last check (score label `#findatex-score`, HTML report, `FinDatExReport.writeXlsx` via `FxtExcelTheme` with the marked Source sheet, one-shot online rules `FinDatExOnline` = `LEI-LIVE*` / `ISIN-LIVE*` over `Gleif.cache()` / `Isin.cache()`, kind `ONLINE`, never in `FinDatExScore`); score = port of the validator's `QualityScorer` (40/20/15/15/10); telemetry `findatex_check`; `FinDatExRunner` (UI-free: `collect` / `check` / `checkAll` → `FileResult`) behind the panel's Check Folder… (`FinDatExReport.writeBatchXlsx`, test seams `FinDatExSession.folderSource` / `saveTarget`) and `fxt-cli findatex` (`cli/FinDatExCommand`, `--template-version` because `--version` is picocli's)),
`xbrl` (runs the user's Arelle, `ArelleRunner`). `pkmeldewesen` (FMA pension fund reports pfq/pfa/pfe, own switch `pk.enabled` like FundsXML; `PkTaxonomy`
store `~/.freeXmlToolkit/pk-meldewesen/<version>/` + stable `_active/` schema copies, ZIP import; `PkRuleCheck` runs the
rule stylesheet of the active taxonomy folder (`PkTaxonomy.rules`: copy of the bundled `rules/pk-pfq-rules.xslt`, kept
up to date via `.pk-pfq-rules.bundled.sha256` while unchanged, a user-changed or ZIP-supplied copy is never overwritten;
`PkRuleCheck.setRulesLocator` set by the plugin, catalogue `PkRuleCatalog.active()`) (`resultsOnly`, `internal` = INT_*
checks, `relaxedRules` = `pk.rules.relaxed`: rules the regulator does not check → status `I`, `PkRelaxedRulesDialog`) → `PkLocator` lines → `PkRuleValidator`;
`PkReportPdf` = the rule report as PDF/A-3 (XSLT param `pdf` → identity pass `mode="pdf"` + `pdf-css`, landscape `#all`/`#legend` need an explicit `width: 273mm` because openhtmltopdf lays out at the first page's width; optional `Stamp` check data, embedded XML, PAdES signature + TSA via `service/pdf/{PdfA3Renderer,PdfAttachments,PdfSigner,TsaClient}`, tests validate with veraPDF `PdfAValidation`); `PkDictionary` labels from the workbooks (`labels.json`) → `PkDescriber` / `PkCodeHover`; `PkGridSetup`, `PkSubmission`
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
