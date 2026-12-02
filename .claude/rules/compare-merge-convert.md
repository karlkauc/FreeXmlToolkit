---
paths:
  - "src/**/service/XmlStructuralDiff*"
  - "src/**/service/FolderComparison*"
  - "src/**/service/ThreeWayMerge*"
  - "src/**/service/DataFormatConverter*"
  - "src/**/service/XmlSpreadsheetConverterService*"
  - "src/**/service/spreadsheet/**"
  - "src/**/controls/diff/**"
  - "src/**/MergeView*"
  - "src/**/MergeFilesDialog*"
  - "src/**/FolderCompareView*"
  - "src/**/*Spreadsheet*"
  - "src/**/XsltProfil*"
  - "src/**/XsltProfile*"
  - "src/**/ProfileView*"
  - "src/**/ProfileTabs*"
  - "src/**/FlameGraph*"
  - "src/**/DataConversionAction*"
  - "src/**/cli/Compare*"
  - "src/**/cli/Merge*"
  - "src/**/cli/Convert*"
---

# Compare, Merge, Conversion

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
