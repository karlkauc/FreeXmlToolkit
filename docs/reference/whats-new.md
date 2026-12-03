---
description: "What the next FreeXmlToolkit release brings, with links to the release notes of every version."
---

# What's New

The highlights of each release. The complete notes and all downloads are on the
[GitHub Releases page](https://github.com/karlkauc/FreeXmlToolkit/releases); the version you are
running is shown under **Help → About FreeXmlToolkit**.

Below: what the next release brings. The released versions are on [What's new in 3.x](whats-new-3.md)
(current release 3.7.0) and [2.x](whats-new-2.md).

## Unreleased

- **Guessed paths in the MCP server.** `schema_describe` and `fundsxml_describe` no longer stop at a path that
  does not exist: a guess close to exactly one element (`/FundsXML4/RedemptionAllowance/Period`,
  `Asset/AssetDetails/Bond/Issuer/LEI`) describes that element and says so in `requested_path`; otherwise the
  answer lists `similar_paths`. In `fundsxml_describe`, the codes of child elements come with their meaning.
  [More](../automate/mcp-server.md)
- **Software rendering after a drawing error is no longer permanent.** With rendering set to **Auto**, one error of
  the graphics pipeline used to keep the computer on the slower software rendering for good. Now hardware rendering
  is tried again after five starts; only a second error keeps software rendering.
  [More](settings.md)
- **MIC codes in the identifier check.** Market identifier codes (ISO 10383) are checked too: **Check Identifiers
  Online**, the identifier checker of the FundsXML, ESMA Reporting and KAG-Meldewesen panels (**Look up in the MIC
  list**), optionally every validation, and `fxt-cli mic` / `validate --mic`. MICs are found in FundsXML `StockMarket`
  and `Exchange`, MiFIR/EMIR `TradVn`/`TradgVn`/`MIC` and AIFMD market codes; a MIC not in the list is an error, an
  expired one a warning. The public list is downloaded from www.iso20022.org and renewed after a week - no code of a
  document leaves the computer. Settings → MIC list, policy `mic.allowed`.
  [More](../industry/identifier-lookup.md#mics-market-identifier-codes)

- **Sitemap for the HTML documentation.** With a site address (*Site URL* on the Documentation page,
  `--site-url` in `fxt-cli xsd-doc`), the generated site gets a `sitemap.xml` for search engines: the start page,
  the type lists, the data dictionary, the schema diagram and every named complex and simple type. The element
  pages are left out. [More](../automate/cli-transform.md#xsd-doc)

- **Schematron code lists.** A code list a Schematron loads with `doc()` or `document()` that is missing is now
  reported with the path where it was looked for (next to the Schematron), not a path in the application's folder.
  A code list given as a URL is no longer read as an empty document - which made every value "unknown" - but
  reported, with how to make it available: next to the Schematron, or mapped in the Schema Library.
  [More](../guides/validate/schematron.md#troubleshooting)

- **Better answers from small AI models.** *Ask AI* in the Query Console no longer offers a query that finds nothing
  and uses names the document does not have: the model gets the names back with look-alikes and tries again. The
  outline sent to the model always contains the elements the question names and shrinks to fit the request instead
  of being left out; the model is told to use only names
  from it and to answer "how often" questions with counts, most frequent first. When the provider read only part of
  a request (Ollama with its default context length), the AI panel says so. The reasoning of thinking models
  (`<think>`) no longer counts as an answer. [More](../guides/ai-assistant.md#local-models)

- **10 more FundsXML data-quality checks for the core data.** *Run Data Quality Checks* and every validation of a
  FundsXML document now also check elements together that the schema checks only one by one: AssetType is a known
  code and matches the asset details and the position details, amounts marked isFundCcy (isShareClassCcy,
  isSubfundCcy) are in that currency, SingleFundFlag matches SingleFund or Subfunds, share classes start after their
  fund, distributions are paid after ex and record date, a fee's minimum is not above its maximum; hints for
  incomplete coupons and security positions without units or nominal.
  [More](../industry/fundsxml.md#data-quality-checks)

- **FundsXML schema knowledge for AI agents.** With the FundsXML extension on, `fxt-cli mcp` offers
  `fundsxml_find_element`, `fundsxml_describe`, `fundsxml_map_field`, `fundsxml_overview`,
  `fundsxml_modelling_guide`, `fundsxml_changes`, `fundsxml_skeleton` and `fundsxml_coverage`: where a value goes,
  what is allowed at a path, which element carries a TPT, EMT, EET or EPT datapoint, how FundsXML models references
  and look-through, what a version changed, a validated minimal document to start from, and how completely a document
  fills its core records (funds, share classes, positions, assets, ...) and its template datapoints - from the published schema of the active version. Plugins can add such tools too
  (`PluginContext.addAiTool`; documents are read by the application through `documentInputs()`).
  [More](../industry/fundsxml.md#schema-knowledge-for-ai-agents)

- **Minified files open in the Tree view.** An XML, JSON or YAML file with a line of 50,000 characters or more
  no longer blocks the window while the text editor lays the line out (three times 4.5 s on a Mac for a 100,000
  character line). It opens in the Tree view, and a bar offers to format it - then the text shows - or to show
  the text as it is. Pasting such a line into the text view switches to the Tree view the same way (an 8 MB
  minified JSON pasted into a new document froze the window). [More](../guides/edit-xml/large-files.md#opening-a-file-in-the-viewer)

## Released versions

- [3.x](whats-new-3.md) - 3.0 to 3.7.0, the current release
- [2.x](whats-new-2.md)
