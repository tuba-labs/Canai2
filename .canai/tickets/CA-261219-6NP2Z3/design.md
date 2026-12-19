# Cooperative resource leases

## Integration baseline

Pinned `test` commit `4a904e631de647fcda03c3e09db91a10b8d42892` includes scheduling, managed MCP and live progress support. No outstanding prerequisite identified. Coordinate shutdown changes with CA-261219-R37YCT and queue presentation with CA-261218-ZLRSLT. Resource waiters retain their worker slots. Keep dependency scheduling in CA-261219-C6CYTQ independent.

## Scheduling and ownership

- Add optional `maxResourceLeases` to `BoardSettingsDbo`, default 1. Reuse the 1–10 scheduling slider and validation in `BoardSettingsResolver`, `BoardSettingsForm` and `board-settings.html`. Persist in application `board-settings.yml`. Exclude board overrides. Leave both worker limits unchanged.
- Introduce an application-wide `ResourceLeaseManager` in `app.ai`. Initialize from `loadScheduling()` and apply successful application saves immediately, in save order.
- Protect a FIFO queue, active grants and run lifecycle with one lock. Each run has at most one pending acquisition or active UUID lease. Concurrent acquisitions join the same pending result or recover the existing grant. Wait outside the lock. Request interruption must preserve the pending result and queue position.
- Grant from the head while holder count is below capacity. Drain on enqueue, release, completion and limit changes. Decreases preserve holders. Release requires matching owner and lease ID. Duplicate releases are harmless. Stale IDs cannot affect subsequent grants.

## Managed MCP

Use one `PromptType` eligibility predicate covering implementation, merge, revert and their three resume variants. `TicketHarnessRunner` supplies the exchange identity and captured timeout to `HarnessRunManager`. Create a fresh run capability before launching an eligible `WORKSPACE_WRITE` harness with board MCP support.

Extend `BoardMcpAccess.Scope` and the per-request transport context in `BoardMcpController`. Preserve revision binding and external read-only credentials. Register `acquire_resource_lease(reason)` and `release_resource_lease(leaseId)` through `BoardToolSet`. Use the SDK's `addToolFilter` for discovery and independently authorize every call. Never accept ownership from tool arguments or capture it in the cached board endpoint.

Validate bounded, nonblank reasons and UUIDs. Return an explicit grant with `leaseId`. Keep credentials and reasons out of ticket history. On launch failure or `run.completion()`, atomically close ownership, revoke access, remove pending requests, wake waiters and release grants. Reject late calls. Cancellation requests and progress teardown must leave held capacity intact until process shutdown completes. Preserve MCP availability during deployment drain.

## Waiting and Codex

Codex documents a [60-second default MCP timeout](https://developers.openai.com/codex/config-reference/). [Code Mode yields independently](https://github.com/openai/codex/blob/main/codex-rs/code-mode-runtime/src/service.rs). Increasing the MCP timeout alone cannot prevent repeated inference.

- Configure the existing managed `canai` override in `CodexCli` for eligible writes only. Set `tool_timeout_sec` to the captured harness timeout, default 3,600 seconds. Preserve one registration and existing project configuration.
- Prefer direct invocation using `omit_tools_from=["code_mode","deferred"]`. [Codex 0.178.0](https://github.com/openai/codex/blob/rust-v0.178.0/codex-rs/core/src/tools/spec_plan.rs#L353-L403) can ignore this setting under strict Code Mode. In that case request a long yield and continue observing the same pending cell. Verify both paths experimentally.
- Block acquisition server-side until grant or the remaining run budget reaches a reporting reserve of 30 seconds, capped at 10% of the configured timeout. Respect credential expiry. Return a terminal timeout without granting when the budget expires. Allow one retry for an interrupted transport against the same acquisition. Never extend the overall harness deadline or expire an active holder independently.

## Instructions and visibility

Add `prompts/shared/resource-lease.md` through `PromptCatalog.instructions()` for exactly the six eligible types. Existing assembly includes it with bundled, application and board templates. Require explicit acquisition before intensive builds, tests or application launches, immediate release in failure-safe cleanup, and no lease for lightweight work. Suspend progress messages and polling while waiting. Resume reporting after grant. Never proceed with intensive work without a grant.

Extend `TicketProgress` with an optional one-based global queue position matched to the active exchange. Render **Waiting for resources · Position N** in `fragments/tickets.html` instead of the progress bar, including before any percentage arrives. Reuse board polling and update `ticket-progress.js` for the detail view. Restore ordinary progress on grant. Preserve stage, activity, history and worker heartbeats.

## Verification

- Offline fixtures with controlled futures, clocks and barriers. Cover three concurrent workers, cross-board FIFO, live resizing, retry races, stale releases, authorization, delayed cancellation, launch failure, drain and late requests. Check settings restart persistence, all prompt variants and overrides, board placement, queue movement and unchanged ticket records.
- Run `.\mvnw.cmd test`, Checkstyle and targeted `PowerShellDeploymentIT#waitsForWorkAndDeploysTheRevisionPublishedDuringDrain`.
- Separately verify MCP discovery with isolated `CODEX_HOME`, synthetic credentials and App Server status/tool calls without a model turn. Compare real managed Codex executions with immediate grants and a controlled 180-second hold under direct and nested invocation. Record CLI version, effective settings, acquisition timestamps, retries, model sampling spans and actual input, cached and output tokens. Use `turn.completed` for exec and cumulative counter differences for resumed App Server turns. Require no repeated short inference cycles during the hold. Exercise success, failed operation and near-deadline timeout. Document measured results and retain the lowest-inference reliable configuration.

Design only. No code changes, automated tests or paid experiments performed. Live feature lookup could not resolve `CODEX_HOME` in the sandbox, and elevated lookup approval failed. Effective Code Mode behavior remains an implementation verification item.