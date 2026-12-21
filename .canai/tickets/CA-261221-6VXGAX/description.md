Record how long Canai takes to prepare AI runs for ticket workers and investigation chats. Make the measurements available for benchmarking so we can identify worthwhile performance improvements before introducing workspace warming or changing Git behaviour.

An investigation of existing board timestamps estimated median preparation times of 2.07 seconds for chat messages, 4.16 seconds for tickets reaching their first AI run and 5.04 seconds for tickets reaching implementation. Workspace creation alone took approximately 2.01 seconds. These estimates use filesystem timestamps and exclude some preparation work, including the initial ticket Git refresh and Codex startup.

## Measurement boundaries

Start timing ticket work when the worker successfully claims the task, before the workflow refreshes the repository. Start chat timing when the message attempt begins, before refreshing testing. Keep time spent waiting for ticket pickup separate from preparation.

Record the time until harness invocation and, where supported, the first actual model request. Distinguish harness startup from model inference and response generation. Preserve separate measurements for classification and the main ticket operation so classification does not obscure the time until implementation begins.

## Preparation breakdown

Measure applicable phases independently in milliseconds, including worker scheduling after pickup, Git fetch and synchronization, workspace creation or reopening, configured setup hooks, prompt and context preparation, waiting for harness capacity, and harness startup. Distinguish fresh workspaces from resumed workspaces and new chats from follow-ups.

Use reliable elapsed-time measurements and preserve the existing execution boundaries in TicketWorkers, BoardTicketWorkflow, InvestigationRunner, HarnessRunManager and the managed agent service. Support both local and managed execution. Record only timing information and the identifiers needed to associate it with the existing attempt. Keep credentials, raw telemetry and environment data out of persisted history.

## Reporting

Expose the preparation breakdown alongside ticket execution statistics and investigation message metrics. Provide a board-level benchmark summary with sample counts, median and 95th percentile for each measured phase and total preparation time. Allow comparisons between operation types and fresh versus resumed work.

Keep existing elapsed, active, workflow overhead and harness timing calculations consistent. Preparation must not be counted twice. Older records and unavailable measurements must remain readable and distinguishable from measured zero durations. Preserve completed phase measurements when preparation fails or is interrupted.

The exact placement of the aggregate benchmark summary is left to design. Follow the existing UI design conventions.

## Scope exclusions

Keep this ticket focused on measurement and reporting. Preserve the shared testing checkout for investigations, isolated ticket workspaces, Git freshness checks, branch handling, publication protocol and existing scheduling behaviour. Do not introduce checkout pools, caching optimizations or performance thresholds as part of this work.