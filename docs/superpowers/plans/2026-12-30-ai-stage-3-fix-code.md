# AI Assistant Stage 3, Action 1 — Fix with AI for XSLT and Schematron

**Design:** [2026-12-30-ai-fix-code-design.md](../specs/2026-12-30-ai-fix-code-design.md). Branch
`feature/ai-stage-3-actions`, one commit per step, not pushed until the maintainer says so. No invariant test is
weakened, no new dependency. Each step starts with a failing test.

## Step 1 — Checks that say whether they ran

- `XsltTransformationEngine.checkStylesheetResult(...)`: diagnostics, or the reason why the stylesheet was not checked.
  `checkStylesheet` keeps its contract and delegates.
- `SchematronServiceImpl.compileError(String text, File file)`: compiles a text in memory, includes resolve against the
  file's folder, nothing is written; the message, or empty.
- Tests: static `doc()`, missing include, clean stylesheet; undeclared variable, unknown function, an `sch:include`.

## Step 2 — `CodeFixVerifier`

- The parts of `ProblemFixVerifier` that do not depend on the validation (reading the proposal, planning, comparing
  problems and places) are shared, not copied. Its behaviour and its tests stay unchanged.
- Rules of the design: ran before and after, gone, nothing new, compiles, nothing removed, no constant test.
- Tests per rule, each with a candidate that would pass without the rule.

## Step 3 — Request

- `ContextBuilder.forCodeProblem(...)` with excerpt and declarations; instructions for code (correct the cause, do not
  delete, no constant test).
- Below *Excerpts* nothing is sent. Tests with marker values at `SCHEMA` and `STRUCTURE`.

## Step 4 — Action

- `AiActions.fixProblem` chooses by the type of the active document and the source of the finding. Texts of open
  modules are passed along, as in the live check.
- Texts in both bundles. UI tests: a verified XSLT fix, a verified Schematron fix, a deletion that is not verified,
  nothing sent at a lower level.

## Step 5 — Evaluation, documentation, finish

- Evaluation cases for both languages; a run with a local model, result in `docs/superpowers/reports/`.
- `docs/guides/ai-assistant.md`, `docs/reference/whats-new.md`, both rule files.
- Affected tests and quality gates here; the complete suite once, after action 3.

After that: design and plan of action 2 (one fix for a group of problems), then action 3 (Schematron rule from a
description).
