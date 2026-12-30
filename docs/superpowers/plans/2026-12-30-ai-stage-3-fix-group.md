# AI Assistant Stage 3, Action 2 — Fix a Group of Problems

**Design:** [2026-12-30-ai-fix-group-design.md](../specs/2026-12-30-ai-fix-group-design.md). Branch
`feature/ai-stage-3-actions`, one commit per step, not pushed until the maintainer says so. Each step starts with a failing test.

1. **Sandbox for proposals.** `FixProposal` evaluates the XPath (and the value expression) with `SandboxedQuery` and hands
   nodes and values to the planner. Tests: a file, an environment variable and an endless expression are refused; all tests of
   the single fix stay unchanged.
2. **`GroupFixVerifier`.** The checks of the design; one test per check with a candidate that would pass without it, a group
   of 2,000 problems within the time limit, one line per document, problems without a column.
3. **Request.** `ContextBuilder.forProblemGroup`; marker-value tests at `SCHEMA` and `STRUCTURE`, also for the feedback.
4. **Action and panel.** Menu item in `ProblemsPanel.groupMenu`, list of all changes in `AiProposalView`, one undo step.
   Texts in both bundles, UI tests, light and dark.
5. **Evaluation and documentation.** Three group cases, a run with local models, guide, release notes, rule files.
