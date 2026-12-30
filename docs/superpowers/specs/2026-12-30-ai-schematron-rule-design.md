# A Schematron Rule from a Description — Design

**Status:** 2026-12-30, stage 3 of the AI work, action 3 of 3. Branch `feature/ai-stage-3-actions`.

**Basis:** [analysis of 2026-12-30](../reports/2026-12-30-ai-assistant-analysis.md), "Schematron aus Fachtext"; rules in
`.claude/rules/ai-integration.md`.

## Problem

Business rules arrive as sentences: "the weights of all positions add up to 100 %". Turning one into Schematron needs
XPath, the namespaces of the vocabulary and the structure of a schema. A rule that is wrong is worse than none: it
either never fires, and nobody notices, or it fires everywhere.

## Behaviour

1. Validation panel → Tools → **Schematron rule with AI…** (only while AI is on). The dialog asks for
   - the **rule** in the user's own words,
   - a **correct document**, by default the active XML document,
   - optionally a **wrong document**, which the rule must report,
   - where the rule goes: a new Schematron, or one that is open in a tab.
2. The model writes a complete small Schematron with this rule. Without a wrong document it also names **one change** that
   makes the correct document wrong (XPath and new value, like a fix).
3. The application checks the rule and shows it with the report in the AI panel.
4. **Open as new document**, or **Add to *name*** (one undo step, refused after that Schematron changed).

## Verified means

| Check | Why |
|---|---|
| Only Schematron rules: a schema with patterns, rules, asserts, reports, variables and namespaces; nothing included, no XSLT | The rule is code of the provider; this is all a business rule needs |
| The Schematron check reports no error, and it compiles | |
| The rule applies: at least one rule fires on the correct document | A context that matches nothing is silent too |
| The correct document has no finding | |
| The wrong document has a finding | Without this, `test="true()"` would pass |
| Added to an open Schematron, the whole still compiles | Prefixes may clash |

When the model proposed the wrong example itself, the report says so and shows the change. Such a check proves that the rule
reacts to what the model had in mind, not that it had the right thing in mind.

When the correct document has findings, the rule may be right and the document wrong. The report lists the first findings, so the user can tell.

## The rule runs isolated

The normal Schematron run may read local files (`doc()` for code lists). A rule from the model runs on its own: no other file,
no environment, no network, no Java properties, with a time limit. This holds for compiling too. Once the user has added the rule to a
Schematron, it is the user's rule and runs like every other.

## What is sent

The description is always sent. Of the document the same as for a question to the Query Console: at *Schema only* the outline
of the XSD, and nothing at all without an XSD; at *Structure* the outline of the document; at *Excerpts* also sample values. Reference data and FundsXML terms as there.
Of an open Schematron only its query binding and namespace declarations are sent, at every level. Repair rounds below *Excerpts* name only the failed
checks and, for errors in the rule itself, the message of the compiler, which holds no document value.

## Not part of this action

Quick fixes for the new rule, several rules at once, changing existing rules (the fix of action 1 and follow-ups serve that), XQuery binding.

## Residual risk

A verified rule separates two documents. Whether it states the business rule in all cases remains the user's judgement; the
guide says so.
