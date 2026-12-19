## Purpose

Give users visibility into resource consumption while Canai is running so they can make informed decisions about agent parallelism and resource lease limits. Make it possible to correlate CPU and memory pressure with agent activity and token consumption.

## Metrics page

Add a global **Metrics** page accessible from the main navigation beside App settings. Aggregate activity across all boards in the current Canai instance.

Follow the ui-design skill and existing application styling. Present a compact summary of current and peak measurements, followed by aligned time-series graphs.

| Metric | Display |
|---|---|
| CPU usage | Equivalent logical cores in use and percentage of total capacity |
| Memory usage | Used physical memory in GB and percentage of total physical memory |
| Reported tokens per minute | Total with input, cached input and output breakdown |
| Running agents | Number of active harness runs |
| Resource leases | Occupied leases and configured capacity |
| Waiting for resources | Number of queued resource requests |

Show current values and observed peaks within the selected time window. Include total CPU and memory capacity so absolute values are easy to interpret.

Provide separate CPU, memory and token throughput graphs sharing the same time axis. Allow selection of 5 minutes, 15 minutes, 1 hour and 6 hours, defaulting to 1 hour. Make individual measurements and their timestamps available when inspecting the graphs.

## Resource measurement

Use machine-wide CPU and physical memory measurements as the proposed initial scope. This captures the pressure from coding agents, builds, compilers and test processes alongside Canai itself. Clearly label the scope because unrelated applications also contribute to these measurements.

Use Java operating system management interfaces where supported. Handle unavailable measurements gracefully without displaying misleading zero values. Express CPU consumption in equivalent logical cores by multiplying the utilization fraction by available logical processor capacity.

**Open question for review:** Is machine-wide monitoring sufficient for the first version, or should Canai and its child processes also be measured separately? Machine-wide monitoring is recommended initially to keep implementation complexity low.

## Token accounting

Measure reported token consumption over a rolling 60-second interval across harness runs. Reuse the existing TokenUsage contract and harness execution infrastructure.

CodexServerTurn receives incremental usage notifications, while the regular Codex CLI integration currently obtains usage from completed turns. Consume incremental usage where available and account for completion-only usage when reported. Avoid counting cumulative updates, resumed thread history or final totals more than once.

Cached input is already included in the input token count. Distinguish uncached input, cached input and output when presenting the breakdown. Preserve the distinction between unavailable telemetry and known measurements.

Explain on the page that completion-only reporting can produce spikes and that reported throughput may lag actual consumption. Do not fabricate a distribution of tokens across a run.

## Collection and retention

Use a shared application-wide in-memory metrics service. Sample every five seconds independently of whether the page is open. Maintain a bounded six-hour rolling history, approximately 4,320 samples, and discard expired measurements. Refresh the visible page every five seconds.

Keep only numerical measurements and timestamps in the metrics history. Do not introduce a database, metrics files, external monitoring service or persisted configuration. Restarting Canai clears the history.

Integrate with HarnessRunManager and ResourceLeaseManager for activity measurements. Preserve existing execution, cancellation, failure diagnostics, token accounting and lease scheduling behavior. Metrics collection must remain observational and must not interfere with agent execution.

## Exclusions

Automatic throttling, alerts, long-term historical reporting, per-ticket resource attribution and scheduling changes are outside this scope.

## Location

Make it accessible from an icon to the left of App Settings