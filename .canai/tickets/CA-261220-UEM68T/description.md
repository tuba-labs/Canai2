## Objective

Allow Canai to deploy and restart while AI agents continue working uninterrupted. The new Canai instance should reconnect to active runs and collect results without repeating work, losing progress or consuming additional agent tokens through restarted prompts.

The solution must work across harnesses. Use Codex as the first production implementation and accommodate future harnesses such as Claude Code and OpenCode through the same execution contract.

## Current behaviour

Canai already supports managed deployment handover between two application instances. RestartAdmission and WorkDrain currently wait for active ticket workers and AI operations to finish before transferring runtime ownership.

HarnessRunManager launches agents within the application lifecycle. Process output, completion callbacks, managed MCP connections and resource leases depend on the running application. Ticket leases record child process identity for recovery, but cannot reconnect to an existing execution.

## Proposed architecture

Introduce a separately launched Java agent service in the existing repository. The launcher manages one service per Canai runtime, shared across all boards and harnesses. Ordinary Canai deployments leave this service running.

Expose a versioned, authenticated local API for starting, inspecting, observing, cancelling and collecting runs. Reuse the existing Harness and HarnessRegistry abstractions where practical. Keep provider-specific execution details inside harness adapters.

The agent service owns harness processes, output capture, progress, telemetry, execution deadlines, cancellation, managed MCP connectivity, resource lease coordination and retention of uncollected results.

Canai retains responsibility for scheduling, prompt rendering, ticket ownership, workflow decisions, response validation, ticket persistence and Git operations.

Keep native conversation resumption, forking and compaction optional harness capabilities. Execution continuity must work independently of those capabilities. Keep Canai run identities separate from provider conversation identifiers.

## Run lifecycle and recovery

- Assign each invocation a stable Canai run ID. Reuse the existing prompt exchange UUID for ticket work and preserve the exact credential-free prompt before invocation.
- Make submission idempotent by run ID. A genuine retry receives a new exchange UUID.
- Persist sufficient execution metadata and terminal results to allow the application to reconnect. Retain completed results until Canai acknowledges successful recording.
- During managed handover, stop admitting new work and safely finish application-owned mutations. Detach from continuing harness executions without cancelling them or waiting for their completion.
- When the new application acquires ownership, reconcile outstanding runs before allowing competing work. Restore progress and occupied scheduling capacity, collect completed results and handle failed runs through the existing workflow.
- Preserve exclusive ticket and workspace ownership. Prevent stale workers from recording results or launching duplicate executions. An unknown or unreachable run requires safe reconciliation before another execution can start.
- Preserve existing response validation, write-once exchange history, timing, token usage, reports and other execution evidence. Handle repeated result delivery and lost acknowledgements safely.

## Deployment and compatibility

Keep the existing deployment ownership, routing, rollback and draft preservation guarantees. Managed MCP access must remain usable during application replacement, including existing board scope, knowledge revision, permissions, credential expiry and resource lease restrictions. Keep credentials and raw execution events out of ticket history.

Manage agent service startup and compatibility automatically. Support graceful draining when the agent service itself requires an upgrade. Document service lifecycle, recovery and compatibility behaviour.

Review the existing deployment and worker drain tests to distinguish application replacement from an intentional full shutdown. Cover the new behaviour with offline harness fixtures and the relevant managed deployment integration scenarios.

## Scope and design questions

Implement the shared service and Codex integration. Adding Claude Code and OpenCode adapters is outside this ticket. Native provider pause and resume is unnecessary for planned application restarts.

Determine during design how interactive investigations, advice and other AI operations reconnect across deployment, including browser-facing streaming and operations currently tied to an HTTP request. Preserve their existing behaviour and explicitly identify any operations that still require draining. Define the recovery policy for an unexpected agent service failure separately from ordinary Canai replacement.