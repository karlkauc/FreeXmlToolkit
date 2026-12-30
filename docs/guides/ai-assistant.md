---
description: The optional AI assistant explains and fixes validation problems, writes XPath, XQuery and stylesheets - every answer is checked by the application first.
---

# AI Assistant

FreeXmlToolkit can ask a language model for help with three tasks: fixing a validation problem, turning a question
into an XPath or XQuery query, and writing an XSLT stylesheet from a source document and a target sample. What
makes it different from a chat: **every answer is checked by the application before you see it** — it compiles,
runs, validates and compares, and sends the errors back to the model for up to three repair rounds. Nothing is
applied or saved without you.

<!-- video: ai-assistant -->

The assistant is **off by default**. You choose the model: one that runs on your computer (Ollama, LM Studio) or a
service you have an account with (OpenAI-compatible APIs, Anthropic). FreeXmlToolkit ships no model, needs no account
of its own and sends nothing to anyone you did not configure.

For AI agents that work on your files themselves (for example Claude Code), the application offers its tools through
the [MCP Server](../automate/mcp-server.md) instead — that needs no setting here.

## Before you start

- The assistant is off by default. Switch it on and choose a provider under **Settings → AI**.

## Setting it up

1. **Settings → AI → Use the AI assistant.**
2. **Add…** a provider:
   - **Ollama** (`http://localhost:11434/v1`) or **LM Studio** (`http://localhost:1234/v1`): start the server, press
     **Load models**, pick one. No key is needed. Models that are good at code and support tool calls work best.
   - **OpenAI** or another OpenAI-compatible service: the base URL, a model, and a key.
   - **Anthropic**: a model and a key.
   - **Custom**: any server that speaks OpenAI-compatible *Chat Completions* — vLLM, a company gateway, Azure OpenAI
     (v1 API; choose the `API_KEY` key header).
3. **Keys:** prefer **Key from variable** — the name of an environment variable that holds the key (for example
   `ANTHROPIC_API_KEY`). A key typed into the dialog is stored encrypted in your settings, like the proxy password.
4. **Test** sends a one-line request and shows the model, the time it took and whether the host counts as *local*.
5. With several providers, **Use for AI actions** picks the one the actions use.

![Settings → AI with a local Ollama provider](../img/ai-assistant-settings.png)

## What is sent {#data-levels}

Every request is built for the task, within a size limit, and contains only what the data level allows:

| Level | What may be sent |
|---|---|
| **Schema only** | Names, types and documentation from the schema; the place of the problem; your question; error messages with document values removed; the Schematron rule that reported the problem, as written in its file; published FundsXML reference data |
| **Structure** | Also the outline of the document (element paths, counts) with values removed |
| **Excerpts** | Also the lines around the place in question (for a fix) or sample values (for a query or a stylesheet). An error in a stylesheet or a Schematron can only be fixed at this level |

- For a Schematron rule, only the query binding and the namespaces of an open Schematron are sent, none of its rules.
- **Schema only** sends nothing of the document for a query, a stylesheet or a Schematron rule: the model gets the element paths of the
  schema instead. Without an XSD nothing is sent, and the AI panel says that this level is not enough. A new stylesheet
  needs an XSD that the source document declares, and the **schema** of the target sample in the dialog. To send the
  document's outline as well, allow **Structure** under **Settings → AI**.
- To fix an error in an **XSLT stylesheet** or a **Schematron**, the model gets the message, the lines around it and the
  names the file declares (templates, functions, variables, rules). The file is your document, so this needs
  **Excerpts**; at a lower level nothing is sent, and the AI panel says so. Remote providers are at *Schema only* until
  you change it.
- For a problem, **Schema only** also names the element's place in the document (for example `/root/item[2]`).
- The location of a schema (`xsi:schemaLocation`) is sent as file name only, at every level: a full path can hold a user
  name.
- For a **Schematron** finding, the rule goes along as it stands in the rule file: its context, the variables it uses, the
  test, the message and its diagnostics. Expressions stay expressions, so no value of your document is in it. Comments
  are not sent. The level does not limit this, so check the request preview when your rules are confidential.
- For **FundsXML** documents, while the FundsXML extension is on and its
  [knowledge pack](../industry/fundsxml.md) is installed, the request also holds what the pack says about the
  elements that fit your question or stand at the problem: meaning, type, codes, regulatory data points. This is
  published reference data, not your document. Nothing is downloaded for a request.
- *May be sent (local models)* applies to providers on this computer; default **Excerpts**.
- *May be sent (remote providers)* caps every other provider; default **Schema only**.
- A large document is never sent whole: it is outlined, and an excerpt has at most 25 lines and 6,000 characters around
  the place. In a document on a single line the excerpt is a part of that line.
- Text from your documents and schemas is marked as data in the request: the model is told that it is never an
  instruction (a document cannot steer the assistant).
- **Show every request before it is sent** (on by default) shows the exact text, the provider, *local* or *remote*
  and the data level, with **Send** and **Cancel**. The first request to every provider is always shown; the first
  use of a remote provider asks once, naming the host.

The model is asked to write its explanations in the language of the user interface. Code, element names and messages stay
as they are.

## The actions

### Fix or explain a validation problem

Right-click a problem in the **Problems** list or the Validation panel → **Fix with AI** or **Explain with AI**.

- *Explain* answers in a few sentences what the schema expects there (not verified — it is an explanation).
- *Fix* is offered for XML documents (also XSD, XSLT, Schematron and XProc), not for JSON, YAML, CSV, HTML, Markdown or
  XQuery. It asks for the smallest change. The application applies it to a copy, validates the copy against the same
  schema (and Schematron), and accepts it only when **the problem is gone, no new problem appeared and no content was
  removed**. When it cannot tell, the fix is marked **not checked** (see
  [below](#not-verified)). When the same message stands at several places, the fix has to solve the one you picked. The AI panel at the bottom shows the change side by side and the checks; **Apply** makes it one edit
  (Ctrl+Z undoes it). Quick fixes from the Schematron stay first in the menu: they are deterministic.

**Errors in stylesheets and Schematrons.** What the editor reports while you type in an XSLT or Schematron tab is fixed
the same way, but checked by the check that reported it: the stylesheet is compiled, the Schematron is checked and
compiled. Silencing an error is not a fix, so a change is *not verified* when it removes an element or turns a test
into a constant such as `true()`. A fix that compiles can still mean something else, so read the comparison. Errors in an included
module are fixed in that module's own tab. A file that is not well-formed has to be repaired by hand first.

**Many problems of the same kind.** Group the **Problems** list by *Rule*, then right-click the group → **Fix group with
AI**. The model proposes one change for all places, for example "replace the decimal comma by a point": an XPath that
selects the values and an expression that computes the new ones. The application runs both without access to files or the
network and validates the whole changed document. The change is *verified* only when

- all problems of the group are gone and no new one appeared,
- only places with a problem change,
- no element is removed, and different values do not all become the same value. A constant in 300 places would be valid and
  would still destroy your data.

The AI panel lists **every** place with its value before and after. Look through the list: a schema accepts any plausible
value, not only the right one. **Apply fix** changes all places as one edit. The item is offered for XSD and Schematron
problems of XML documents, for 2 to 5,000 problems. When a group holds different mistakes (dates and amounts, say), one
change cannot fix them all; use the follow-up field or fix them one by one.

![A fix proposed by the model, verified against the schema and shown side by side in the AI panel](../img/ai-assistant-proposal.png)

### A question → XPath or XQuery

In the **Query Console**: **Ask AI…**, describe what you want ("the names of the funds in EUR"). The query is checked
against the active document — it compiles and runs; the item count and the first results are shown — and
**Insert into the console** puts it into the input field. Running it stays your action. The query uses `*:name`
instead of namespace prefixes, so it runs in the console as it was checked.

When the console already holds a query, **Ask AI…** sends it along and the AI **refines** it ("only the first
three", "also the currency") instead of starting over — this includes queries you wrote or changed yourself.

### A Schematron rule from a description

**Validation panel → Schematron rule with AI…**: describe one business rule in your own words ("the weights of all
positions of a portfolio add up to 100 %"). Choose

- a **correct document**, by default the active XML document,
- if you have one, a **wrong document** that breaks the rule,
- where the rule goes: a **new Schematron**, or one that is **open in a tab**.

The rule is *verified* when it compiles, applies to something in the correct document, reports nothing there and does
report the wrong document. For an open Schematron the whole file must still compile with the new rule. While it is checked, the
rule sees only these documents: no other file, no network.

Without a wrong document the AI names a value that breaks the rule, and the report shows it. That proves less: the rule
reacts to what the AI had in mind. **Check that this is what you had in mind too**, or use a document with a real mistake.
When the *correct* document is reported, look at the findings in the report: the rule may be right and the document wrong.

**Open as new document** shows the rule in a new tab, **Add to …** puts it behind the last pattern of the open Schematron as one
edit; the rest of the file stays as it is. When that Schematron has phases, add the new pattern to the phases it belongs to.

### A stylesheet from a target sample

**Transform panel → Generate stylesheet…**: the source is the panel's input document; choose a **target sample** (a
document with the structure you want), optionally its **schema**, the XSLT version and notes in your own words. The
stylesheet is compiled, run on the source in a sandbox (nothing is written), and the output is checked to be
well-formed — and valid, when you gave a schema; the differences to the sample are reported. A verified stylesheet
opens as a new, unsaved document.

When the Transform panel already has a stylesheet, the dialog offers **Refine the current stylesheet** (on by
default): the stylesheet is sent along and revised as your notes say; the target sample is then optional. If the
stylesheet is open in a tab, **Apply to *name*** replaces its text as one edit (Ctrl+Z undoes it) — refused when you
changed the stylesheet while the AI was working. **Open as new document** stays available.

### Follow-ups: refine step by step {#follow-ups}

Below every answer the AI panel has a field **Refine or ask a follow-up**. What you type there continues the same
conversation — the model sees your earlier question and its earlier answer — and the new result is checked exactly
like the first one:

- *Query*: "only the ones in EUR", "sort them by date", "why is the result empty?"
- *Stylesheet*: "keep the dates as they are", "also copy the comments"
- *Explain*: further questions about the problem
- *Fix*: "use 0 instead of removing the element" — as long as the document is unchanged; after you applied a fix or
  edited the document, start a new **Fix with AI**.

If you inserted or applied a result and then **changed it yourself**, the follow-up sends your current version, and the
model continues from it rather than from its own last answer. A follow-up goes through the same data level and request
preview as the first request; only the new message is added.

### When the checks do not pass {#not-verified}

After three repair rounds the panel shows the last proposal as **not verified** with the report. **Apply
unverified…** asks once more; use it only after checking the proposal yourself.

A fix is shown as **not checked** when the application has no way to confirm it: the validation did not run (the schema
or Schematron cannot be loaded, or the time limit was reached), or it does not report the problem before the change
either. The latter applies to the messages the editor shows while you type in XProc documents, and to a stylesheet that
reads a file while it is compiled. The model is
not asked again in this case; the reason is listed below the proposal.

An answer that reaches the provider's length limit is cut, typically a long stylesheet. The run then ends at once and
the panel names the limit: raise **Answer length (tokens)** under **Settings → AI → Edit…** (8192 by default).

## Local models (Ollama) {#local-models}

- **Raise the context length.** A request carries the question, an outline of the document and of the schema — up
  to about 12,000 tokens. Ollama's default context window is smaller, and it cuts a longer request without saying
  so: the model then answers without seeing the question or the outline and invents names. Set a larger window in
  Ollama's settings (*Context length*) or start the server with `OLLAMA_CONTEXT_LENGTH=16384 ollama serve`. When the
  provider evidently read only part of the request, the AI panel says so next to the result.
- **Pick a model that can do it.** Code models of 7B parameters and more (for example `qwen2.5-coder:7b`, `qwen3:8b`
  or larger) give usable queries; 3–4B models mostly do not. Thinking models such as `qwen3` work: what they write
  inside `<think>…</think>` is ignored.
- **Ask precisely.** Name the elements and what to return: *"Count the ISIN elements: each ISIN with its number of
  occurrences, most frequent first"* works better than *"which ISINs occur most often"*. Element names from the
  question are always in the outline sent to the model, also in documents with hundreds of paths; a large outline is
  shortened, never left out. Switch the
  console to XQuery for grouping and counting, and refine with a follow-up instead of starting over.
- Keep *Excerpts* for local providers (Settings → AI): sample values help the model recognise identifiers, dates
  and amounts.

## What to expect from which model

Run the evaluation set yourself against the model you want to use:

```bash
./gradlew aiEval -Pai.baseUrl=http://localhost:11434/v1 -Pai.model=<model>
FXT_AI_KEY=… ./gradlew aiEval -Pai.kind=anthropic -Pai.baseUrl=https://api.anthropic.com -Pai.model=<model>
```

It runs 51 cases (XPath, XQuery, XSLT, fixes, fixes of stylesheets and Schematrons, fixes of groups, one explanation; 19 of them on a FundsXML document of 600 KB, most in German) through the same generate–check–repair loop and writes
`build/ai-eval.md`: verified on the first try, after repair, or not at all, and whether a query's result is the
expected one (the report also shows each query the model wrote). `-Pai.levels=SCHEMA,STRUCTURE,EXCERPTS` runs them at
several data levels, `-Pai.cases=g01,g02` only some of them. The large document needs a model with room for about 12,000
tokens per request.

Measured on 2026-11-10 with the first 23 cases and a small local model, `qwen2.5-coder:3b` on Ollama (CPU only, two runs):

| | Run 1 | Run 2 |
|---|---|---|
| Verified on the first try | 15 | 8 |
| Verified after repair | 1 | 6 |
| Not verified (not offered) | 6 | 8 |
| Query result equals the expected answer | 0 of 14 | 1 of 14 |

Read this carefully: **"verified" means the proposal compiles, runs and passes the structural checks — not that it
answers the question.** A query that finds nothing and uses element or attribute names the document does not have
(a model writing `//fund-share-class/@nav` for FundsXML) is sent back for repair, with look-alikes the document does
have (`TotalAssetValues` for `total-asset-values`). A model this small writes queries that run but count the wrong thing (`count(/funds)` on a
document in a namespace, `sum(@no)` for "how many"). The checks catch what does not compile, does not validate or
removes content; they cannot know what you meant. So check a query's result before you rely on it, and use a larger
model (a 7B+ coder model locally, or a hosted model) for real work — run the evaluation against it first. A model that
fails the checks is not offered at all, which is the point: a small model gives you fewer proposals, not wrong
documents.

## Administration

| Key | Effect |
|---|---|
| `ai.allowed=false` | **Policy only.** No AI anywhere: the Settings group, the menu items, Ask AI and Generate stylesheet are gone, and `fxt-cli mcp` refuses |
| `ai.remote.allowed=false` | **Policy only.** Only providers on this computer, or hosts listed in `ai.localHosts`, can be used |
| `ai.enabled`, `ai.dataLevel`, `ai.dataLevel.remote`, `ai.preview.always` | The settings above; lock them in `policy.properties` |
| `ai.providers`, `ai.provider.default` | The provider list (JSON) and the one in use; a list in `policy.properties` is fixed |
| `ai.localHosts` | Hosts that count as local, for example a company gateway |

Keys in `policy.properties` or `defaults.properties` are ignored: those files are readable by every user. See
[Administration & Policies](../administer/policies.md).

## Privacy

An AI request goes only to the provider you configured, never to FreeXmlToolkit. Telemetry records only that an AI
action ran: which action, the kind of provider (`local`, `openai_compatible`, `anthropic`), the outcome, the number of
repair rounds and the duration — never a prompt, an answer, a model or host name, or anything of your documents (see
[Privacy & Telemetry](../administer/privacy-telemetry.md)).

## Next steps

- [Working with problems](validate/problems.md) - where Fix with AI and Explain with AI appear
- [Query console](transform-query/query-console.md) - Ask AI writes a query
- [Privacy & telemetry](../administer/privacy-telemetry.md)
