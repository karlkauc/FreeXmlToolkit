# XSL-FO conformance corpus

All 780 FO documents of Apache FOP 2.12's layout-engine test suite
(`fop/test/layoutengine/standard-testcases`), see `NOTICE`. They cover practically every FO object and
property FOP supports: blocks, inlines, tables, lists, page masters, markers, footnotes, floats, images in
every format, SVG, bookmarks, links, leaders, citations, writing modes, change bars, `fox:` extensions.

## What is tested

`FoConformanceCorpusTest` (`service/fo/conformance/`) renders each document twice:

1. **Reference:** plain Apache FOP, base URI = the case's folder, default resource resolver.
2. **FreeXmlToolkit:** `FopRunner.renderFo` with the file as `RenderContext` (secure parser, restricted
   resolver, base folders, metadata) — the path the PDF panel, scenarios and `fxt-cli fop` use.

What the reference renders, ours must render too: same page count, no warning/error event the reference
did not raise (FOP reports a missing image as an event, not as an exception). What the reference rejects,
ours must reject with a message. FOP's own layout checks are not repeated: FOP tests them upstream.

The cases refer to images as `../resources/images/…`, so every image case also checks that relative
references resolve against the FO file's folder.

## Known deviations

| Case | Why |
|------|-----|
| `external-graphic_src_uri` (http image) | Remote resources are blocked on purpose; the reference run blocks http/https/ftp too, so no test needs the network. |
| `block-container_reference-orientation_bug36391` | Trips an `assert` inside FOP (tests run with `-ea`); skipped by an assumption. |

## Updating

```bash
# fetch and verify fop-<version>-src.tar.gz, unpack it, then:
python3 -I scripts/fo-corpus-extract.py <fop-src>/fop/test src/test/resources/fo/conformance/cases
```

`-Dfxt.fo.corpus=<folder>` runs the same comparison over any other folder of `.fo` files (e.g. a
customer's FO output).
