---
paths:
  - "src/**/service/fo/**"
  - "src/**/FopRunner*"
  - "src/**/FoProcessor*"
  - "src/**/FopPanel*"
  - "src/**/FOPService*"
  - "src/**/cli/Fop*"
  - "src/main/resources/fo/**"
  - "docs/guides/publish-pdf.md"
---

# External XSL-FO Processors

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

**Built-in render path** (`FOPService.renderFo`): relative references resolve against
`RenderContext.baseFolders()` = FO file's folder → XML's → stylesheet's (base URI = first; a missing file is
looked up in the others via `FOPService.relocate`); none = working directory. Inputs are read with
`EncodingSniffer.load` (never `readString(UTF_8)`). The FO is parsed by the secure SAX parser (external DTD not
read); an entity the parser skips for that is reported as WARN event `SKIPPED_ENTITY_EVENT_ID`. A run that fails
after opening the output deletes the truncated PDF. **Conformance corpus:** `src/test/resources/fo/conformance/`
= all 780 FO documents of FOP 2.12's layout-engine suite (`scripts/fo-corpus-extract.py`, `NOTICE`, `CORPUS.md`);
`FoConformanceCorpusTest` renders each with plain FOP and with `FopRunner.renderFo` and requires the same outcome
(page count, no extra WARN/ERROR events; ~70 s); `-Dfxt.fo.corpus=<folder>` for another folder.
`FoRenderPathTest` covers what the corpus does not (encodings, base folders, DTD/entities, XXE, truncated PDF).
