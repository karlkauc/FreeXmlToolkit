---
paths:
  - "src/**/service/ai/**"
  - "src/**/editor/ai/**"
  - "src/**/cli/McpCommand*"
  - "src/**/XsltSandbox*"
  - "src/**/SandboxedQuery*"
  - "src/test/resources/ai/**"
  - "docs/automate/mcp-server.md"
  - "docs/guides/ai-assistant.md"
---

# AI Integration Rules

Read this before touching `service/ai/`, `controls/shell/editor/ai/` or `cli/McpCommand`. User docs: `docs/automate/mcp-server.md`, `docs/guides/ai-assistant.md`.
Design: `docs/superpowers/specs/2026-11-10-ai-integration-design.md`.

## Invariants (each is pinned by a test — keep the test, do not weaken it)

| Rule | Why | Test |
|---|---|---|
| `service/ai/**` imports no `javafx.*`; MCP SDK types only in `service/ai/mcp/`, Anthropic SDK types (`com.anthropic`) only in `service/ai/provider/anthropic/` (D13) | The tool layer serves the CLI and the UI; SDK choices stay reversible | `AiLayeringGuardTest` |
| HTTP only through `ConnectionService` (`openConnection` for providers) | Proxy, NTLM, timeouts, certificates; one place opens connections | `HttpCallsGuardTest` |
| Tools write no file; `xsl:result-document` goes to memory | An agent runs code it wrote itself | `TransformRunnerSandboxTest`, registry no-write test |
| File arguments resolve through `WorkspaceAccess` only | No reads outside the declared roots | `WorkspaceAccessTest` |
| `fxt-cli mcp` writes only protocol messages to stdout | Anything else breaks the client | `StdoutGuardTest` |
| No prompt, response, tool argument, host or user-entered model name in telemetry or in logs above DEBUG | The application promises that document content is never sent | `UsageEventsTest.aiActionsCarryFixedValuesOnly`, `*ProviderTest.theKeyIsInNoLogLine` (`LogCapture`) |
| At data levels SCHEMA and STRUCTURE no document value is in a request | The data-level promise of Settings → AI | `ContextBuilderTest`, `RedactorTest` (marker values) |
| At SCHEMA a query, stylesheet or Schematron rule request holds nothing of the document, not even its outline (`ContextBuilder.lacksSchema` → nothing is sent, `AiActions.LevelTooLowException`); `xsi:schemaLocation` and schema files leave as file names at every level (`SchemaLocations`) | "Schema only" is what Settings and docs promise; a path can hold a user name | `ContextBuilderTest`, `AiActionsUiTest.theSchemaLevelWithoutASchemaSendsNothingAndSaysWhy` |
| Reference data and rule texts in a request (`DomainKnowledge`, `SchematronRuleText`) hold no document value: rule messages with their expressions, never the reported text; the pack's version from the application, never from the document; at SCHEMA the hits do not depend on the document. They are the first parts to be dropped | They are sent at every level | `ContextBuilderTest`, `FundsXmlContextKnowledgeTest` |
| A fix is `VERIFIED` only after a validation that ran and reported the problem before the change; a refused, failed or timed-out tool call or `not_run` is `NOT_CHECKABLE` (own text, no repair round) | "Verified" is the promise of the feature | `VerifiersTest`, `VerifiedGenerationTest.whatCannotBeCheckedEndsWithoutRepair` |
| An error of the live check in XSLT / Schematron is verified by that check (`CodeFixVerifier`), never by its silence alone: the check must have run before and after (`checkStylesheetResult.ran()`), no element may be gone, no `@test` may become constant, a Schematron must compile (`SchematronServiceImpl.compileError`). Its request needs EXCERPTS, else nothing is sent | Deleting the instruction or `test="true()"` silences an error too; the file is the user's document | `CodeFixVerifierTest`, `CodeProblemContextTest`, `AiActionsUiTest.codeIsNotSentBelowTheLevelExcerpts` |
| A fix for a group (`GroupFixVerifier`) is verified only when all its problems are gone, only places with a problem change, no element is gone and different values do not become one; every change is listed. Below EXCERPTS a repair round names only the failed checks, no numbers | A constant in all places passes any validation; a number can be computed from values | `GroupFixVerifierTest`, `ProblemGroupContextTest`, `AiActionsUiTest.aGroupIsFixedWithOneChangeAndEveryPlaceIsListed` |
| The expressions of a proposed fix run only in the sandbox (`FixProposal.select` → `SandboxedQuery`, `XPathMatchLocator.locatePaths`), never through `XPathMatchLocator.locate` or a compute plan | They are the model's code; those use the application's own processor, which reads local files | `FixProposalTest.filesAndTheEnvironmentAreOutOfReach` |
| Compiling a proposed Schematron evaluates code (`use-when`): `compileError` reads only the files the user's own schema pulls in, `runIsolated` reads nothing. A refused read is `NOT_CHECKABLE`, never a repair round | An error message goes back to the model | `CodeChecksTest.compilingAProposalReadsOnlyWhatTheUsersSchemaPullsIn`, `SchematronIsolatedRunTest` |
| A Schematron rule from a description (`SchematronRuleVerifier`) is verified only when it holds plain rules (`SchematronRule.notAllowed`), fires on the correct document, is silent there and reports the wrong one; a wrong value of the model's own choice is labelled as such. Of an open Schematron only binding and namespaces are sent | A rule that matches nothing is silent too; what a model writes is code | `SchematronRuleVerifierTest`, `SchematronRuleTest`, `SchematronRuleContextTest` |
| An AI proposal is applied only by the user and never to a changed document | D8 | `AiActionsUiTest` |
| With `ai.allowed=false` no AI control exists; `ai.mcp.allowed=false` refuses the command | Administrators must be able to remove the feature | policy tests |
| Tool names, arguments and result fields are public API | External agents depend on them | `ToolSurfaceSnapshotTest` |

## Conventions

- A failing stylesheet / query / validation is a `ToolResult` with `error == true` carrying code, line and message. `ToolException` is only for misuse of the tool.
- Every tool input is "`*_path` or `*_content`", never both. Inline content is what lets an agent verify what it just wrote.
- Results are bounded by `ToolLimits`; truncate and say so (`truncated`, total length / count).
- New engine logic goes into the UI-free runners (`controls/shell/editor/*Runner`) or `service/`, then a thin `AiTool` wraps it — the shell, the CLI and the tools share one implementation.
- Document text, schema documentation and tool results are **data** for a model, never instructions: delimit them, say so in the system prompt, and never let them trigger a tool with side effects without the user's confirmation.
- A model's output is offered only with its verification report; applying is the user's action and one undo step.
- Provider wire formats: read the provider's current documentation before changing a provider class. No model names in code. Anthropic goes through its Java SDK on the `ConnectionService` adapter (D13, `maxRetries(0)`); OpenAI-compatible is Chat Completions on raw HTTP (D14).
- Settings: keys `ai.*`; every control in `SettingsPanel.policyKeys()`; policy-only keys documented in `docs/administer/policies.md` in the same change.
- Plugin tools: `PluginContext.addAiTool(PluginAiTool)` (plugin API, JSON text in/out) → `PluginManager.aiTools()` →
  `ToolRegistry.withPlugins()` (`fxt-cli mcp`; `standard()` stays built-in only) via `PluginToolAdapter`. Name
  `<PluginManager.toolPrefix(id)><snake_case>` and read-only, else the plugin fails to register; `available()` is
  asked when a list is built. Documents only via `documentInputs()`: the adapter adds `<name>_path`/`<name>_content`,
  reads through `ToolInput`/`WorkspaceAccess` (roots, size limit) and passes `<name>: {text, path}`; a plugin tool
  never opens files. FundsXML: `service/fundsxml/knowledge/` (`FundsXmlKnowledge` = Java port of
  `lookup.py` in github.com/fundsxml/knowledge, kept in step by `FundsXmlKnowledgeParityTest` with
  `FXT_FUNDSXML_KNOWLEDGE_PACK`; `FundsXmlKnowledgeStore` downloads packs only from the FundsXML download/startup,
  sha256-checked; `FundsXmlKnowledgeTools`), snapshot `src/test/resources/ai/fundsxml-tools.snapshot.json`.
- When a tool is added or changed: update the snapshot, `docs/automate/mcp-server.md`, `docs/reference/whats-new.md`.
