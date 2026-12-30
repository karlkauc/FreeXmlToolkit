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

# AI and MCP

Rules and invariants: `.claude/rules/ai-integration.md`; design `docs/superpowers/specs/2026-11-10-ai-integration-design.md`.
`service/ai/tool/`: `AiTool` (name, description, JSON-Schema input, `call` → `ToolResult` text + structured JSON +
error flag; a failing artefact is a result, `ToolException` only for misuse), `ToolRegistry` (sorted; `standard()` =
validate, xpath, xquery, xslt_transform, xspec_run, document_outline, schema_outline, schema_describe, sample_xml,
schematron_check, compare; each call on a virtual thread under `ToolLimits.timeout`, abandoned workers counted by
`runawayCount()` — Saxon-HE cannot be interrupted), `WorkspaceAccess` (roots as real paths, `util/RootedPaths`),
`ToolArgs` (unknown keys refused), `ToolInput` (`x_path` | `x_content`), `ToolSchemas`, `SchemaCache`.
Sandbox (`service/XsltSandbox`): a Saxon processor per run compiled with `ALLOW_EXTERNAL_FUNCTIONS` on (else no
`xsl:result-document`) and `lockDown` before running (else `system-property()` reads Java properties), result
documents in memory, reads only in the roots (+ allowed URI prefixes for bundled resources), no environment, deadline
via a trace listener (stylesheets compiled with tracing), 16 M output cap. Users: `XsltTransformationEngine.transformSandboxed`
(`TransformRunner.xsltTransformSandboxed`), `SandboxedQuery` (XPath / XQuery), `XSpecRunner.sandboxed`.
`service/ai/context/`: `SchemaSlice` (what an XSD declares at an instance path; JSON + compact text; outline, bounded
tree), `XmlOutline` (StAX, paths/counts/samples, no values with `samples=false`). `service/ai/mcp/`: `McpToolServer`
(the only place with MCP SDK / Reactor types — `AiLayeringGuardTest`; SDK 2.2.0, revisions ≤ 2025-11-25, structured
results also as JSON text), `StdoutGuard`. CLI `cli/McpCommand` (`fxt-cli mcp --root --tools --list-tools`; sets
`fxt.schema.localCopies=false`; exits after 3 runaways). Policy `ai.allowed`, `ai.mcp.allowed` (`service/ai/AiPolicy`,
`AdminPolicy`). Public surface pinned by `ToolSurfaceSnapshotTest` (`src/test/resources/ai/mcp-tools.snapshot.json`,
regenerate with `-Dfxt.ai.updateSnapshot=true`); `ToolsWriteNothingTest` calls every tool and checks no file changed.
Docs: `docs/automate/mcp-server.md`.
**AI assistant (Phase 2, off by default):** `service/ai/provider/` — `ChatProvider` (`ChatRequest`/`ChatResponse`/
`ChatMessage` with opaque `providerState` replayed unchanged, `ToolCall`, `StopReason`, `ProviderException` kinds,
`CancelToken`), `OpenAiCompatibleProvider` (Chat Completions on `ProviderHttp` over `ConnectionService`, SSE via
`SseReader`, token field per config, no `tool_choice`), `provider/anthropic/AnthropicProvider` (official SDK
`anthropic-java-core` on `ConnectionServiceHttpClient`, `maxRetries(0)`, no temperature — API 2026-10-21),
`ProviderConfig`/`ProviderPreset`/`ProviderStore` (`ai.providers`, `ai.provider.default`), `ProviderSecrets`
(`ai.provider.<id>.apiKey` encrypted via `isPasswordProperty` `.apiKey` suffix, or `apiKeyEnv`; never from policy/defaults),
`Providers.create`. `service/ai/context/`: `ContextBuilder` (`forProblem`/`forQuery`/`forStylesheet`, data in
`<document-data>`/`<schema-data>` blocks, D12 rule in the system prompt), `DataLevel` (SCHEMA/STRUCTURE/EXCERPTS),
`ContextBudget`, `Redactor`, `SchemaCache` (moved here), `SchematronRuleText` (the assert/report of a finding by `@test`, then
message pattern; includes only below the rule file's folder), `DomainKnowledge` (+ `Source`; FundsXML:
`service/fundsxml/knowledge/FundsXmlContextKnowledge` over the installed pack, wired by `FundsXmlPlugin.contextKnowledge()`),
language of explanations from the caller (`I18n.locale()`). `service/ai/agent/`: `VerifiedGeneration` (append-only,
max 3 repairs; a refusal, `NOT_CHECKABLE` and `ANSWER_CUT` = length limit end at once), `CandidateExtractor`, verifiers `QueryVerifier` (`SandboxedQuery`, document prefixes
NOT declared — like the Query Console), `XsltVerifier` (tools xslt_transform/validate/compare), `ProblemFixVerifier`
(FixProposal JSON → `XPathMatchLocator`/`XPathReplacePlanner`/`EditPlan`, problem reported before and gone after, compared by number and place over all problems + no new + no content removed),
`CodeFixVerifier` (live-check errors of XSLT / Schematron: `checkStylesheetResult`, `SchematronCheckRunner` + `compileError`;
shares `FixProposal` and `ProblemComparison` with it; request `ContextBuilder.forCodeProblem` with `CodeDeclarations`), `GroupFixVerifier` (one change for a group, `forProblemGroup`,
`ProblemPlaces`; `AiActions.groupItems` in `ProblemsPanel.groupMenu`, `AiChangeList`; validation shared in `DocumentValidation`),
`SchematronRuleVerifier` (rule from a description: `ContextBuilder.forSchematronRule`, `service/SchematronRule` = parse / `addTo` an
open Schematron, `SchematronServiceImpl.runIsolated`; `AiActions.askForSchematronRule` → `SchematronRuleDialog`, Validation panel),
`InAppToolContext`. Every action is an `AiConversation` (UI: transcript replayed append-only, follow-ups from the
AI panel's field re-verified with the same extractor/verifier; `placed(text, now)` tracks a taken-over result so a
follow-up sends the user's edits as `<current-artifact>`; `ContextBuilder.forQuery/forStylesheet(…, current)` refine
what the console / Transform panel holds, `followUpMessage`; telemetry `meta.turn`). `AiSettings` (`ai.*`), `AiPolicy.remoteAllowed`. UI `controls/shell/editor/ai/`: `AiState`
(availability property the entry points bind to), `AiSettingsPane` (Settings → AI group, removed under
`ai.allowed=false`, saves at once), `AiProviderDialog`, `AiSendPreviewDialog` + `AiConsent`, `AiProposalView`
(bottom dock "AI", stale check = document identity + revision + text), `AiActions` (explain/fix from
`ProblemsPanel`/`ValidationPanel` menus, Ask AI in `QueryConsole`, Generate stylesheet in `TransformPanel`),
`GenerateStylesheetDialog`. Telemetry `UsageEvents.aiAction` (fixed values only). Eval: `./gradlew aiEval -Pai.baseUrl=…
-Pai.model=…` (`src/test/resources/ai/evals/cases.json`, `-Pai.levels=…`, `-Pai.cases=…`; `EvalContextTest` checks without a model which
needed names are in the requests, known gaps in `context-gaps*.txt`, the second list with `FXT_FUNDSXML_KNOWLEDGE_PACK`). Docs: `docs/guides/ai-assistant.md`.
