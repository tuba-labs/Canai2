Allow multiple workers to implement tickets concurrently while limiting simultaneous CPU- and memory-intensive operations. Use cooperative resource management through the existing Canai MCP server. The coding agent decides which operations require a lease, and Canai controls available capacity.

## Settings and resource management

Add an application-wide scheduling setting for maximum concurrent resource leases, defaulting to 1. Keep it independent of write and read-only parallelism.

Implement an in-memory FIFO lease manager shared across all boards within one Canai instance. Apply configuration changes without restarting or interrupting existing lease holders. When capacity decreases, allow outstanding operations to finish before admitting additional work under the new limit.

## MCP integration

Add two MCP tools.

- `acquire_resource_lease(reason)` waits for available capacity and returns a lease ID.
- `release_resource_lease(leaseId)` releases capacity immediately.

Bind ownership to the authenticated managed harness run. Restrict lease operations to eligible managed write runs and preserve read-only access for external MCP clients. Prevent one run from releasing another run's lease. Make retries safe against duplicate grants and preserve queue position across acquisition retries.

Use the existing HarnessRunManager completion lifecycle to remove abandoned queue entries and release outstanding leases when a run finishes, fails or completes cancellation. Avoid releasing capacity prematurely while cancellation is still stopping processes.

## Agent instructions

Add one shared instruction through PromptCatalog for implementation, implementation resume, merge, merge resume, revert and revert resume. Include it when custom prompt overrides are used.

Instruct agents to acquire a lease before resource-intensive operations such as compilation, running full test suites or launching applications. Allow lightweight operations without a lease. Wait for an explicit grant before proceeding and release immediately after the operation finishes, including on failure.

Suspend agent progress reporting while waiting. Avoid model-driven polling and unnecessary tool calls. Resume normal reporting once granted.

## Waiting and visibility

Display Waiting for resources and queue position on the board using Canai's own live progress information. Preserve the existing workflow stage and ticket history.

Investigate Codex MCP tool timeouts and Code Mode behaviour. Configure acquisition to minimise repeated model inference during long waits. Prefer server-side waiting with bounded, safe retries where necessary. Verify whether direct MCP tool invocation is needed. Account for the existing overall harness timeout and document the chosen behaviour when queue waits approach it.

## Scope exclusions

No lock files, lock directory configuration, Janitor jobs, command interception, automatic command classification or hard enforcement. Coordination between independent Canai instances and external scripts is outside scope. Agent compliance remains cooperative.