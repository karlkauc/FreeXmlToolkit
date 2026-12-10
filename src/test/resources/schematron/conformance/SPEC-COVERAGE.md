# Schematron conformance suite — spec coverage

Cases for ISO/IEC 19757-3:2025 (4th edition, "Schematron 2025") on the application's engine
(ph-schematron + SchXslt2 on Saxon). Each folder `<area>/<case>/` holds `schema.sch`, instances `*.xml` with
`<name>.expected` findings and a `case.properties` (keys: see `ConformanceCase.java`).

Run by (all in `src/test/java/org/fxt/freexmltoolkit/service/schematron/conformance/`):

| Test | Layer |
|------|-------|
| `SchematronConformanceTest` | `SchematronService` - every case, findings line by line |
| `SchematronFeatureMatrixTest` | `SchematronService` - generated combinations (container × source × binding × check × outcome × severity × phase) |
| `SchematronConformanceRunnerTest` | `ValidationRunner` - same findings, line numbers, load errors as problems, binding check |
| `SchematronConformanceCliTest` | `fxt-cli validate` - exit code, output, `--phase`, `--param` |
| `SchematronDebuggerParityTest` | the debugger's compiled stylesheet gives the validator's findings |
| `SpecCoverageIndexTest` | this file and the `spec=` entries of the cases agree |

**Line format** (`FindingFormat`): `severity | kind | id | flag | location | message[ | diag=id(role):text; …][ | prop=id(role,scheme):text; …]`,
`-` = no value, `Q{}` dropped from locations, compared sorted.

**Adding a case:** new folder with `schema.sch`, instances and `case.properties` (`spec=` with clause names of the
table below); write the `.expected` files by hand from the spec. `-Dfxt.conformance.update=true` writes missing or
differing `.expected` files from the engine — only as a draft, every line is checked against the spec before a commit.

## Status values

- **covered** — at least one case checks it and the engine conforms.
- **deviation** — the engine differs from the spec; the case documents the spec's behaviour and is skipped
  (`known-deviation=`), or asserts the engine's clear refusal.
- **interpretation** — the spec text allows more than one reading; the note says which one the engine takes and the
  case pins it.

## Clauses

| Clause | Status | Note |
|--------|--------|------|
| schema | covered | root element; not well-formed / wrong namespace / Schematron 1.5 are load errors |
| schema/@queryBinding | covered | xslt, xslt2, xslt3, missing (default xslt2), binding option; SchXslt2 runs all on XSLT 3.0, the runner enforces the binding's XPath version (`SchematronCompatibilityCheck`) |
| schema/@defaultPhase | covered | |
| schema/@id | covered | metadata, no effect |
| schema/@schemaVersion | covered | metadata, no effect |
| schema/@schematronEdition | covered | metadata, no effect |
| schema/@fpi | covered | metadata, no effect |
| schema/@see | covered | metadata, no effect |
| schema/@icon | covered | metadata, no effect |
| schema/@xml:lang | covered | metadata, no effect |
| schema/param | covered | ISO 2025 schema parameters: default value, value from outside (`SchematronOptions.params`, `--param`), wrong type is an error |
| schema/param/@as | covered | the outside value is passed as `xs:untypedAtomic` and converted to `@as` |
| title | covered | no effect on findings |
| p | covered | no effect on findings |
| ns | covered | prefixes; an unprefixed name means "no namespace" |
| pattern | covered | patterns are independent; empty pattern |
| pattern/@documents | covered | the pattern checks the subordinate document; relative URIs resolve against the Schematron |
| pattern/@abstract | covered | |
| pattern/@is-a | covered | unknown abstract pattern is a load error |
| pattern/param | covered | parameters in context, test and message; default value; missing parameter is a load error |
| group | covered | ISO 2025: every matching rule of a group fires (no first-match), together with patterns, with lets and abstract rules |
| group/@abstract | covered | |
| group/@is-a | covered | |
| rule | covered | first matching rule within a pattern wins; same context in two patterns fires twice |
| rule/@context | covered | root, attribute, text(), predicate, union, positional |
| rule/@abstract | covered | an abstract rule never fires on its own |
| rule/@id | covered | |
| rule/@role | covered | belongs to the rule (`svrl:fired-rule`), not to its checks' severity |
| rule/@flag | covered | belongs to the rule, not to its checks |
| rule/@subject | covered | the finding's location is the subject; a check's own `@subject` wins |
| rule/@visit-each | covered | ISO 2025: checks run once per visited node; the location stays the rule context |
| rules | covered | ISO 2025 container for abstract rules (schema and library) |
| extends/@rule | covered | also nested (an abstract rule extending another); unknown rule is a load error |
| extends/@href | covered | ISO 2025 library |
| library | covered | a library alone is not a schema (load error naming it) |
| include | covered | pattern, rule, nested include, phase, diagnostics, sub folders; missing and cyclic includes are load errors |
| let | covered | schema, pattern, rule level; shadowing; in a rule context |
| let/@value | covered | |
| let/@as | covered | |
| phase | covered | `#ALL`, `#DEFAULT`, named phase (`SchematronOptions.phase`, `--phase`); unknown phase is a load error |
| phase/active | covered | patterns and groups; an unknown or abstract pattern is a load error (checked by `SchematronDeclarations`, SchXslt2 leaves it unchecked) |
| phase/let | covered | |
| phase/@from | covered | ISO 2025: the phase validates from the selected nodes |
| phase/@when | deviation | ISO 2025 dynamic phase selection (`#ANY`): SchXslt2 1.11 refuses it ("does not support dynamic phase selection"); the case asserts that clear load error |
| assert | covered | true/false, effective boolean value of node-sets, strings and numbers |
| assert/@test | covered | XPath syntax error and dynamic error are load errors with the processor's message |
| assert/@id | covered | |
| assert/@role | covered | used as severity when `@severity` is missing; any other role is kept as the finding's severity text |
| assert/@flag | covered | |
| assert/@subject | covered | |
| assert/@severity | covered | ISO 2025: info, warning, error, fatal, from a variable; wins over `@role`; default error |
| assert/@diagnostics | covered | single and several; unknown id is a load error (`SchematronDeclarations`) |
| assert/@properties | covered | unknown id is a load error (`SchematronDeclarations`) |
| report | covered | default severity warning |
| report/@id | covered | |
| report/@role | covered | |
| report/@flag | covered | |
| report/@subject | covered | |
| report/@severity | covered | |
| report/@diagnostics | covered | |
| report/@properties | covered | |
| value-of | covered | strings, numbers, sequences (space separated), empty |
| value-of/@select | covered | |
| name | covered | |
| name/@path | interpretation | 5.4.7: "an expression … that returns a string that is the name of a node". SchXslt2 outputs the expression's value (`<name path="@code"/>` gives the attribute's *value*); write `name(@code)` for its name. Skeleton-based engines output `name(@path)` |
| emph | covered | text kept; the space around inline elements is kept (fixed: `SchematronSource.withPreservedMessageSpace`) |
| dir | covered | |
| dir/@value | covered | |
| span | covered | |
| span/@class | covered | |
| diagnostics | covered | |
| diagnostic | covered | `value-of` and `name` in the context of the failing node |
| diagnostic/@xml:lang | covered | text reported |
| diagnostic/@role | deviation | SchXslt2 1.11 does not copy it into `svrl:diagnostic-reference` (case skipped) |
| properties | covered | ISO 2016+ |
| property | covered | dynamic content |
| property/@role | covered | |
| property/@scheme | covered | |
| xsl:function | covered | foreign XSLT functions (xslt2/xslt3 bindings) |
| xsl:key | covered | |
| foreign | covered | foreign elements and attributes are ignored |

## Engine fixes found by this suite

- **Phase selection** was not passed to SchXslt2 (ph-schematron 10.3.6's `phase(…)` does not reach the transpiler):
  now set as SchXslt2's own compile parameter.
- **Whitespace between inline message parts** was lost (`<value-of …/> <value-of …/>` → "ab"): the XSLT compiler
  drops whitespace-only text nodes of the generated stylesheet; `xml:space="preserve"` on the message elements
  keeps it (also for included files, via `SchematronResources`).
- **Compile errors** now carry the transpiler's / XPath compiler's message (`SchematronCompileErrors`) instead of
  "may not be valid XML".
- **Unresolved references** (phase → pattern, diagnostics, properties) were silently ignored: now load errors
  (`SchematronDeclarations`).
- **Findings** carry id, role, flag, pattern, rule, diagnostics and properties (`SchematronValidationError`).
