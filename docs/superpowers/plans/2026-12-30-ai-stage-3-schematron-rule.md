# AI Assistant Stage 3, Action 3 — A Schematron Rule from a Description

**Design:** [2026-12-30-ai-schematron-rule-design.md](../specs/2026-12-30-ai-schematron-rule-design.md). Branch
`feature/ai-stage-3-actions`, one commit per step, not pushed until the maintainer says so. Each step starts with a failing test.

1. **Isolated run.** `SchematronServiceImpl.runSelfContained(xml, schematron)`: findings and fired rules, or why it did not
   run. Tests: a file, the environment, a Java property and a collection are out of reach, also while compiling.
2. **`SchematronRuleVerifier`.** The checks of the design, one test per check with a rule that would pass without it; merging
   into an existing Schematron (`SchematronMerge`: namespaces, position of the pattern, prefix clash).
3. **Request.** `ContextBuilder.forSchematronRule`; marker-value tests at `SCHEMA` and `STRUCTURE`.
4. **Dialog and action.** Entry in the Validation panel, dialog, new document or open tab. Texts in both bundles, UI tests.
5. **Evaluation and documentation.** Three cases, a run with local models, guide, release notes, rule files.
