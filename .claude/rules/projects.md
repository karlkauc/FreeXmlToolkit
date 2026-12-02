---
paths:
  - "src/**/service/project/**"
  - "src/**/ProjectActions*"
  - "src/**/ProjectSettingsDialog*"
  - "src/**/ScenarioRunner*"
  - "src/**/ScenarioCheck*"
  - "src/**/Scenario*Dialog*"
  - "src/**/BindSchemaDialog*"
  - "src/**/TransformPanel*"
  - "src/**/ExplorerPanel*"
  - "src/**/ValidationRunner*"
  - "src/**/ValidationPanel*"
  - "src/**/EditorSchemaBinding*"
  - "src/**/SchemaLibraryService*"
  - "src/**/ShellBootstrap*"
  - "src/**/cli/Scenario*"
  - "src/**/cli/JUnitReport*"
  - "docs/guides/projects.md"
---

# Projects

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
