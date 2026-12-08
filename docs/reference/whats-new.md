---
description: "What the next FreeXmlToolkit release brings, with links to the release notes of every version."
---

# What's New

The highlights of each release. The complete notes and all downloads are on the
[GitHub Releases page](https://github.com/karlkauc/FreeXmlToolkit/releases); the version you are
running is shown under **Help → About FreeXmlToolkit**.

Below: what the next release brings. The released versions are on [What's new in 3.x](whats-new-3.md)
(current release 3.8.0) and [2.x](whats-new-2.md).

## Unreleased

- **ISO Schematron 2025.** Schematron now runs on SchXslt2 and knows the 2025 edition: `sch:group` (every rule
  fires), `@severity` (info / warning / error / fatal, shown as such in PROBLEMS), `@visit-each`, libraries
  (`sch:library`, `sch:rules`, `extends href`), schema parameters and typed variables. Completion, Properties, the
  live check, Quick Fixes, the Schematron documentation and the debugger understand them too. Before, a group was
  silently ignored. Existing schemas keep working, also those that use `xs:` without declaring it. In `.sch` files
  element completion now offers the children of the element at the caret (it only ever offered `schema`).
  [More](../guides/validate/schematron.md#iso-schematron-2025)
- **Empty arguments in the MCP server.** An optional argument given as `""` counts as not given. Small models fill
  arguments they do not need with an empty string; `schema_describe` took `"attribute": ""` as an attribute
  named "" and answered that the element has no such attribute instead of describing the element.
- **Wrong names in `fundsxml_describe`.** When no element has the last name of a path
  (`.../Position/Security`, `DirectReporting/EMT_V1_0`), the answer lists the elements a search for that name
  finds (`named_like`), with their deprecation. The nearest existing path is also found when the path starts
  wrong: `/FundsXML4/Portfolios/Portfolio/Positions/Position/...` points to the position of a fund and its
  children instead of to the root.
- **Stricter guesses in `schema_describe` and `fundsxml_describe`.** A guessed path is described as another
  element only when all its names occur, in order, in that element's path (in `schema_describe` the root
  aside, which a guess may get wrong). `Position/Prices/Price/NavPrice` is
  no longer answered with `Position/Bond/OtherPrices/Price/NavPrice`, which lacks `Prices`; it is offered among
  the similar paths.
- **The Tree view of a large XML document opens at once.** From 20,000 shown nodes on, the root and its children
  are expanded and deeper levels are built when you expand them - before, every node was built at once (5.6 s and
  4.7 GB of memory for a 126 MB file). What you expanded stays expanded after an edit.
  [More](../guides/edit-xml/large-files.md)
- **Open from URL takes file addresses and paths.** A `file:` address or a plain path opens the local file; other
  addresses (`ftp:` …) get a message saying that only http and https can be fetched - before, a `file:` address
  failed with an internal error.
- **Errors in plain words.** Every failure gets a message that says what happened and what to do: a missing file,
  a file locked by another program, a full or read-only drive, denied access, a document that is not
  well-formed, a network problem, too little memory. Errors nobody expected - until now only written to the log
  - show a notice at the bottom right with **Details** and **Send error report…**, once per error and session.
  When memory runs out, the notice links to the memory setting. [More](faq.md)
- **Unreachable schema imports wait 8 seconds, not 30.** An `xs:import` or `xs:include` on a server that cannot be
  reached (firewall, offline) held the first validation up for the full connection timeout (29 s in one report);
  schema downloads now give the connection at most 8 seconds. [More](../administer/offline.md)
- **A schema that is not found is shown clearly and loaded with one click.** When a document refers to a schema
  that cannot be found, a bar above it names the schema and the reason, with **Locate File…** (remembered in the
  Schema Library), **Download** / **Try Again** and **Schema Library…** - no dialog. The status bar says
  "name.xsd missing", PROBLEMS lists it at the reference, and validation no longer says "no schema bound".
  [More](../guides/validate/xsd.md#when-the-referenced-schema-is-not-found)

## Released versions

- [3.x](whats-new-3.md) - 3.0 to 3.8.0, the current release
- [2.x](whats-new-2.md)
