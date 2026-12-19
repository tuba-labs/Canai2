## Integration dependencies

Pinned `test` revision `8d5ff10` contains no MCP service. Integrate after CA-261218-3CK7MC adds ticket tools to CA-261218-B36BPE's authenticated board service. Reuse its transport, authorization and revision-aware knowledge reads. Coordinate the canonical server identity with CA-261218-6Y6Y6J and revision metadata with CA-261218-ULYEVP. Repository installation remains optional.

## Harness boundary

- Extend `HarnessRequest` with an optional, invocation-scoped MCP connection provider. Preserve existing constructors with empty defaults. Add a default-disabled MCP capability to `Harness`, enabled by `CodexHarness`.
- Resolve connections through an application service using the registered board and optional saved `contextRevision`. Never infer board identity from the workspace, prompt or thread ID. Keep knowledge revisions independent of source commits and live ticket lookups.
- Supply the provider in `TicketHarnessRunner` for design, implementation, resume, merge, revert and both rewrite paths. Preserve saved-reply recovery without launching another session. Leave repository cleanup, pricing and quota queries unchanged.
- Supply it in `InvestigationRunner` on every initial turn, follow-up, retry and single-ticket or breakdown fork. Retain explicit thread IDs, abbreviated follow-up prompts and existing fork validation. Only completed chat turns advance the parent conversation.

## Codex connection and lifecycle

Use one canonical `canai` server registration. The proposed transport is Streamable HTTP with a short-lived board-scoped bearer credential, subject to B36BPE's final transport contract. Keep the adapter behind that contract.

`CodexHarness` acquires the connection after scheduling admission. `CodexCli` applies invocation-local `-c mcp_servers.canai...` options before `resume` or `fork`. Use the same key as matching project configuration, preserving unrelated servers. Reject conflicting Canai identities or unsafe transport overrides with a configuration diagnostic. Never modify repository files, user configuration or project trust. See [Codex configuration precedence](https://developers.openai.com/codex/config-basic/) and [MCP configuration](https://developers.openai.com/codex/mcp/).

For HTTP, supply credentials through `bearer_token_env_var` in the individual process environment. Remove inherited Canai credentials and exclude managed secrets from spawned shell commands. Keep secrets out of arguments, URLs, object representations, prompts, responses, diagnostics and persisted history. Enforce board and revision scope on the server for every request.

Close the connection on launch failure or actual `CodexRun` completion, including cancellation and timeout shutdown. Expire abandoned credentials. Preserve `HarnessRunManager` admission and release, process tracking, telemetry, timeout handling, read-only sandbox and workspace-write approval settings.

## Context and recovery

Preserve `${fullTicket}`, inline facts, attachments, feedback and existing reply contracts. Keep legacy memory references readable until ULYEVP introduces ID-based references. Pass required reference metadata separately from rendered text. Bind lookups to the saved revision when present.

Report optional MCP unavailability through board Problems with a safe reason and corrective action. Allow self-contained work and compatible alternate harnesses to continue. For required MCP references, require successful startup and confirmed retrieval at the requested revision. Missing tools, denied access, unavailable revisions or unresolved required reads must prevent successful completion. Never silently substitute current knowledge.

Propagate a typed `AgentException` with an allowlisted explanation through `HarnessRun.await`, `TicketHarnessRunner`, `TicketRewriteController` and `InvestigationRoom`. Preserve the failed exchange and existing retry paths. Retry obtains a fresh connection without changing the pinned source workspace.

## Verification

- Extend `FixtureCodex`, `CodexCliTest` and `CodexHarnessTest` with a local authenticated MCP fixture. Exercise discovery and actual knowledge and ticket reads with absent, matching and conflicting project configuration. Assert one registration and unchanged repository files.
- Run concurrent boards with overlapping record IDs. Verify correct content, rejected cross-board requests, revision isolation, credential expiry and absence of sentinel secrets from arguments, logs, prompts and history.
- Extend `BoardTicketEngineTest`, `TicketRewriteControllerTest` and `InvestigationControllerTest` across initial runs, resumes, retries, both rewrite paths and investigation forks. Verify preserved context and actionable failures for missing required reads.
- Extend `HarnessRunManagerTest` for queued launches, cancellation, timeout, launch failure, unchanged write scheduling and unsupported harnesses. Use fixtures throughout, consuming zero agent tokens.
- Run `mvnw.cmd test`, `mvnw.cmd checkstyle:check` and targeted `TicketFilesystemIT#gitCheckoutPreservesUploadBytesAndExactPromptLineEndings` through `manual-integration`.

Design only. Checkout inspected and unchanged. Tests not run. Upstream MCP transport and authentication remain unresolved integration dependencies.