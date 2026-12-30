# AI Assistant Stage 2 — Evaluation Set and Better Context

**Status:** started 2026-12-30, branch `feature/ai-stage-2-context`. Not pushed until the maintainer says so.

**Basis:** [analysis of 2026-12-30](../reports/2026-12-30-ai-assistant-analysis.md), sections "Bestehende Aktionen
verbessern" and "Messbar machen". Stage 1 (the six fixes) is on `main` (`897532b1f`).

**Goal:** First make it measurable whether a change of the context helps, then improve three things: the text of the
Schematron rule goes along, the model answers in the language of the user interface, and the in-app actions use the
FundsXML knowledge pack.

**Rules:** `.claude/rules/ai-integration.md`. No invariant test is weakened. No new dependency.

## Facts from the code

| Fact | Where | Consequence |
|---|---|---|
| The evaluation set has 23 cases, documents below 1,000 characters, all English, all at `EXCERPTS` | `cases.json`, `AiEvalRunner` | Step 1 |
| `AiEvalRunner` calls `forQuery(doc, null, …)`: never with a schema | `AiEvalRunner` | At `SCHEMA` it would send no names at all; cases need a schema |
| Synthetic FundsXML files of 600 KB are in the repository | `src/test/resources/fundsxml/video/` | No real data needed, no new large file |
| For Schematron, `rule()` is only the `@test`; the message is withheld below `EXCERPTS` | `ValidationProblemFacts`, `Redactor.message` | The model sees a path and an expression, not what the rule means |
| No prompt names a language | `ContextBuilder` | Step 3 |
| Paths are chosen by literal word match | `ContextBuilder.mentions` / `matches` | "Währungen" does not find `Currency` |
| `FundsXmlKnowledge.findElement` ranks by meaning and knows German synonyms | `service/fundsxml/knowledge/` | Reuse it, build no second search |
| When the budget is exceeded, the excerpt around the problem is dropped first (rank 1) | `ContextBuilder.assemble` | New parts may only use room that is left over |

## Step 1 — Evaluation set (before any change of the context)

1. **Cases on a realistic document:** `Global-Equity-Fund_2025-10.xml` (611 KB) with the bundled FundsXML schema:
   questions, fixes (XSD and Schematron) and one stylesheet. Documents and schemas may be given as a resource file.
2. **German questions:** each new question in German, some also in English, so both can be compared.
3. **All three data levels:** the runner takes `-Pai.levels=SCHEMA,STRUCTURE,EXCERPTS` and reports per level and language.
4. **Expected values** are computed with a reference query stored in the case, never typed in by hand. A unit test runs
   every reference query and checks that it returns a non-empty result.
5. **A measure without a model:** every case lists the names its solution needs (`needs`). A test builds the request
   for each level and reports which of these names are in it ("context recall"). It is deterministic, runs in seconds
   and in CI. Names that are missing today are listed as known gaps; closing one shortens the list, a new gap fails.
6. **Baseline:** context recall for all cases, plus a run with a local model on a subset. The computer has no GPU, so
   a complete run on large requests takes long; the report says which model and which cases ran.

## Step 2 — The text of the Schematron rule

- New `service/ai/context/SchematronRuleText`: finds the assert or report in the `.sch` file by its `@test`
  (whitespace normalised) and returns the rule's context, the variables it uses, the message text **as written in the
  file** and the referenced diagnostics. If several match, the message pattern decides; else at most three are sent.
- The text comes from the rule file, not from the finding: `sch:value-of` stays an expression, so no document value gets
  in. Therefore it is allowed at every level. Marker-value tests at `SCHEMA` and `STRUCTURE` prove it.
- Included files (`sch:include`, `sch:extends`) are read only from the folder of the rule file or below.
- `AiActions` passes the active Schematron for explain and fix. No match → the request is as today.

## Step 3 — Answer in the language of the user interface

- `ContextBuilder` gets the language (`I18n.locale()` from the caller, no static access inside `service/ai`). Every system
  prompt says in which language explanations are written, and that code, names and JSON keys stay unchanged.
- Follow-ups keep it, because the system prompt is part of the conversation.

## Step 4 — FundsXML knowledge in the in-app actions

- New interface `service/ai/context/DomainKnowledge`; the FundsXML implementation sits next to the knowledge pack. It is
  used only when the document is FundsXML, the extension is on and a pack is installed. Nothing is downloaded for a
  request.
- **Question:** the hits of `findElement` keep their paths in the outline (this closes the gap for German words) and
  come with their meaning. At `STRUCTURE` and above only paths that occur in the document are kept.
- **Problem:** `describe` for the element at the problem: meaning, type, codes with their meaning.
- **Stylesheet:** hits for the user's notes, as for a question.
- The part is capped at 6,000 characters and uses only room that is left; it never displaces an existing part.
- The pack describes the public schema, not the document. The version is taken from the installed or active schema, never
  from the document, so no document value is revealed at `SCHEMA`.
- Tests use a small synthetic pack. The real pack is optional: `FXT_FUNDSXML_KNOWLEDGE_PACK`, as in the parity test.

## Step 5 — Compare and finish

- Repeat step 1's measurements after each of the steps 2 to 4; result before/after in
  `docs/superpowers/reports/`.
- Update `docs/guides/ai-assistant.md` (what is sent), `docs/reference/whats-new.md`, both rule files.
- Complete `./gradlew test`, at most two parts at a time, and the quality gates.

## Not part of this stage

Context size per provider, structural comparison as a hard check, fixes through tool calls or JSON schema, token
display, prompt caching, new actions (stage 3), agent mode.

## Risks

- **More context can make small models worse.** That is why each step is measured on its own and can be reverted on its
  own (one commit per step).
- **A knowledge hit can be wrong.** Hits are offered as candidates; the verifier still checks the result.
- **A rule file can hold confidential comments.** Comments are never sent; the request preview shows the rest.
