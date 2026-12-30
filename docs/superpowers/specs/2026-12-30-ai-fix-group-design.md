# Fix a Group of Problems with AI — Design

**Status:** 2026-12-30, stage 3 of the AI work, action 2 of 3. Branch `feature/ai-stage-3-actions`.

**Basis:** [analysis of 2026-12-30](../reports/2026-12-30-ai-assistant-analysis.md), "Sammelkorrektur"; rules in
`.claude/rules/ai-integration.md` and `problems.md`.

## Problem

A document often has the same mistake a hundred times: decimal commas, a wrong currency code, a date in the wrong order.
*Fix with AI* solves one row at a time. The problems panel already groups them by rule.

## Behaviour

1. In the PROBLEMS panel, grouped by **rule**, the menu of a group (or of a kind inside it) offers **Fix group with AI**
   for XML documents, when the group has at least two problems with a line and the validation (XSD, Schematron) reported them. Findings
   of the live checks of XSLT and Schematron, plugins and online lookups are left out.
2. The model proposes **one change for all places**: an XPath that selects the nodes, and a value, or an expression that
   computes the new value from the old one. It does not write the document and does not list the places.
3. The application plans the change, applies it to a copy and validates the whole copy once per round.
4. The AI panel shows **every change** in a list (line, element, before, after) with the checks above it. **Apply** is
   one edit and one undo step, refused after the document changed.

## Answer of the model

As for a single fix, plus one mode: `{"xpath", "namespaces", "mode": "SET_VALUE" | "COMPUTE_VALUE" |
"REPLACE_FRAGMENT" | "DELETE", "replacement"}`. For `COMPUTE_VALUE`, `replacement` is an XPath 3.1 expression evaluated
at each selected node, for example `translate(., ',', '.')`. The planner has this mode already.

## Verified means

| Check | Why |
|---|---|
| The validation ran before and after and reported the group before | As for a single fix |
| All problems of the group are gone | Fewer is not enough; the panel says how many are left and where |
| No new error | As for a single fix |
| Only nodes with a problem of the group change | `translate(., ',', '.')` on every amount also turns `1,000.00` into `1.000.00`. Selected nodes whose value stays the same do not count |
| Not more places change than there are problems | Where a problem has no exact place (Schematron), the number is what is left to compare |
| Different values do not become one value | Setting `0` in 300 places passes every validation and destroys the data. If the old values differ and the new ones are all the same, it is not verified |
| No element is removed, also not with `DELETE` | A hundred deletions are not a detail; the user may still apply it unverified |

Whatever fails goes back to the model, at most three rounds. A proposal that is not verified can be applied after a
second confirmation, as today.

## Expressions run in the sandbox

The XPath and the value expression come from the model. They run in `SandboxedQuery`: no files, no environment, no
network, with a time limit. The planner then works with the nodes and values the sandbox returned, and refuses the proposal when
its own selection differs. The XPath of a single fix goes the same way from now on.

## What is sent

| Part | Level |
|---|---|
| Rule, number of problems, paths of the affected elements without positions and how often each occurs | every level |
| Up to five messages, different ones first; values removed below *Excerpts* | every level |
| What the schema declares at the first place, the Schematron rule, reference data | every level, as for a single fix |
| Outline of the document | *Structure* |
| The lines around up to three places, 2,000 characters each | *Excerpts* |

Feedback of a repair round below *Excerpts*: only which checks failed. A number of places or problems could have been
computed from values, since the model wrote the expression.

## Limits

At most 5,000 problems in a group, and the size limits of the validation. Beyond that the menu item is disabled and says why.

## Not part of this action

Several different changes in one proposal, adding a missing attribute (the change is a value or a fragment), groups by object or category, JSON and other formats, several files, a fix
without a validation.

## Residual risk

The new values are plausible to the schema, not necessarily true. That is why the list shows every change and not only a
sample.
