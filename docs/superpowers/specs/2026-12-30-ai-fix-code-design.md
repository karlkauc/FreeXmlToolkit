# Fix with AI for XSLT and Schematron — Design

**Status:** 2026-12-30, stage 3 of the AI work, action 1 of 3. Branch `feature/ai-stage-3-actions`.

**Basis:** [analysis of 2026-12-30](../reports/2026-12-30-ai-assistant-analysis.md), "Fehler in XSLT und Schematron";
rules in `.claude/rules/ai-integration.md`.

## Problem

*Fix with AI* is offered in XSLT and Schematron tabs, but the fix is checked with the `validate` tool, which does not
know the messages of the editor's own checks. Since stage 1 such a fix is honestly marked "not checked". It should be
checked by the check that reported the problem.

## What the checks can and cannot tell

Tried on the current code on 2026-12-30:

| Observation | Consequence |
|---|---|
| `checkStylesheet` returns an empty list for "no errors", but also when it could not check (a static `doc()`, an internal error). A stylesheet with `$undef` and a static `doc()` has no findings | An empty list is no proof. The check has to say whether it ran |
| A missing `xsl:include` is reported alone; every other error is hidden | A correct fix can uncover errors that were there before. It is not verified then, and the errors are listed |
| The Schematron check of the editor misses undeclared variables and unknown functions; the compiler reports both | A Schematron candidate must also compile |
| "Assert must have a 'test' attribute" is reported at 1:1 | The place is not reliable; the model needs more than the lines around it |
| Deleting the instruction, or `test="true()"`, also removes the message | "The message is gone" is not enough for code |

## Behaviour

1. In an XSLT or Schematron tab, *Fix with AI* on a finding of the live check (source `XSLT` / `Schematron`) uses the
   check of that language before and after the change. Everything else in the action stays: smallest change, side by
   side, one undo step, refused after the document changed, at most three repair rounds.
2. **Verified** means all of the following:
   - the check ran on the original and reported the problem there;
   - it ran on the changed copy, and the problem is gone (same rules as for validation: number and place);
   - there is no error that was not there before;
   - Schematron: the copy compiles with SchXslt2, or fails with the same message as the original did (an error the fix
     has nothing to do with);
   - no element was removed, also not with mode `DELETE`;
   - no `@test` became a constant (`true()`, `false()`, a number or a string literal).
3. **Not checked** when the check could not run on the original or on the copy, with the reason.
4. A fix that removes an element is never "verified". The proposal stays available as "Apply unverified", because
   removing can be right (an element that is not allowed there), but only the user can know that.
5. XProc and the findings of an XSD validation of such a file keep the present way.

## What is sent

| Part | Content |
|---|---|
| Problem | Code, message, hint, line, column |
| Path | The element at the place |
| Excerpt | The lines around the place, at most 25 lines and 6,000 characters |
| Declarations | XSLT: version, namespaces, names of templates, functions, variables, parameters, modes, keys. Schematron: query binding, `sch:ns`, names of variables, ids of patterns, rules, phases |

**Data level.** The settings promise that lines around the place are sent only at *Excerpts*. A stylesheet or rule file
is the open document, and it can hold literal values. So the fix needs *Excerpts*; below that nothing is sent, and the AI panel names
the setting. This is the strict reading: no promise changes. Because remote providers are at *Schema only* by default,
the action needs a changed setting there. Loosening this is a decision of the maintainer and not part of this work.

*Explain with AI* is unchanged.

## Not part of this action

Errors in included modules (the row has no place in this document), files that are not well-formed (the change is an
XPath on the document), XProc, XQuery, runtime errors of a transformation, new menu items.

## Residual risk

A fix can compile and still mean something else (`select="''"`). No check can tell; the side-by-side view shows it, and
the guide says so.
