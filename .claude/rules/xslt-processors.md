---
paths:
  - "src/**/service/xsltproc/**"
  - "src/**/service/external/**"
  - "src/**/XsltProcessor*"
  - "src/**/SaxonInstaller*"
  - "src/**/JavaRuntime*"
  - "src/**/TransformRunner*"
  - "src/**/TransformPanel*"
  - "src/**/BatchTransform*"
  - "src/**/ScenarioRunner*"
  - "src/**/cli/Transform*"
  - "src/main/resources/xslt/**"
  - "build.gradle.kts"
  - "docs/guides/transform-query/external-processors.md"
---

# External XSLT Processors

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
