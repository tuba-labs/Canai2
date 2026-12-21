# Resource leases

In **App settings → Board defaults → Scheduling**, set **Maximum resource leases** from 1
to 10. The default is 1. Canai stores `maxResourceLeases` in the application's
`board-settings.yml`. The setting applies to all boards in this runtime. With write
parallelism 3 and one lease, three workers can edit code concurrently and take turns
building. Raising the limit admits queued requests in arrival order. Lowering it lets
current holders finish. Read-only parallelism is independent.

Agents decide which commands need a lease. Canai coordinates cooperating operations within
one runtime. In [managed deployments](windows-deployment.md#agent-service) the agent
service owns the queue, including local repair builds. Replacing Canai preserves the
holder, position, measured wait and original deadline. Independent processes and
scripts can still consume resources.
Waiting occupies a worker slot and counts toward the harness timeout. The running card and
ticket details show **Waiting for resources · Position N**. Positions start at 1 across all
boards. The display uses live state and leaves the step, history and activity time unchanged.

## Managed calls

The implementation, merge and revert prompts and their resume variants include the shared
instructions even with template overrides. Only managed workspace writes for those steps
receive the two extra tools. External credentials and read-only runs retain the ten read tools.

1. Call `acquire_resource_lease` with a short nonblank `reason` (up to 256 characters).
   Suspend progress messages during the call. Start the operation only on `granted: true`
   with a `leaseId`. One run can hold one lease. Repeated calls join its pending request or
   recover its current grant. After a transport interruption, retry once in the same run.
2. Call `release_resource_lease` with that UUID as soon as the operation and its child
   processes stop, including on failure. A duplicate release cannot free a later grant.
   Keep reasons, credentials and lease IDs out of ticket history.
3. On launch failure or harness completion Canai revokes access, wakes pending callers and
   frees held capacity. A cancellation request starts shutdown. Capacity remains held until
   the harness signals completion. Active runs retain MCP access during handover.

## Deadlines and Code Mode

The [Codex configuration reference](https://developers.openai.com/codex/config-reference/)
gives a 60-second default MCP tool timeout. For eligible runs the single managed `canai`
server override sets `tool_timeout_sec` to the captured harness budget (default 3,600 seconds).
The server counts from capability creation, before launch. It stops waiting at the earlier of
credential expiry (two hours) and the run deadline minus the lesser of 30 seconds and 10% of
the budget. The default cutoff is 3,570 seconds after creation. A budget timeout returns
`RESOURCE_LEASE_TIMEOUT`. Report the blocker without running the command. No wait extends
the harness deadline. An existing grant remains held until release or completion.

The managed override prefers direct calls with `omit_tools_from=['code_mode','deferred']`.
This avoids depending on the model choosing a long yield. [Codex 0.178.0 strict Code Mode](https://github.com/openai/codex/blob/rust-v0.178.0/codex-rs/core/src/tools/spec_plan.rs#L353-L403)
can ignore that preference. For nested calls the shared instructions request a dedicated
cell with `yield_time_ms` of 3,600,000 and long waits on the same cell if it yields.

## Controlled measurement, 2026-12-19

Manual Windows runs used Codex CLI 0.178.0, `gpt-6.3-astra` at low effort, ephemeral
`codex exec --json`, a temporary workspace, a loopback Canai server, the managed harness
and synthetic board registrations. No real ticket or repository was used. The prompt included
the shared lease instructions and treated `Write-Output 42` or `exit 3` as the intensive
operation. Each row used a fresh run. For held cases a second board occupied the only slot
until 180 seconds after the waiter appeared. The timeout case kept the slot occupied past
the acquisition cutoff. The nested comparison omitted the direct preference and enabled
`features.code_mode` and `features.code_mode_only` for the measurement only.

Request times below are UTC at the HTTP server, rounded to milliseconds. Token counts come
from `turn.completed` and cached input is part of input. Every case made one acquisition
request with zero retries. Successful grants each had one confirmed release.

| Case | Acquire request | Grant or timeout | Release response | Input | Cached | Output | Sampling spans |
| --- | --- | --- | --- | ---: | ---: | ---: | ---: |
| Direct, immediate | 03:24:01.791 | 03:24:01.809 | 03:24:06.385 | 56,023 | 48,027 | 113 | 4 |
| Direct, 180 s | 03:24:32.118 | 03:27:32.158 | 03:27:37.221 | 56,014 | 48,018 | 121 | 4 |
| Nested, immediate | 03:25:18.191 | 03:25:18.213 | 03:25:21.395 | 40,270 | 36,404 | 149 | 3 |
| Nested, 180 s | 03:25:56.471 | 03:28:56.513 | 03:29:00.732 | 40,071 | 36,333 | 166 | 3 |
| Direct, exit 3 | 03:28:46.629 | 03:28:46.651 | 03:28:51.289 | 56,021 | 48,024 | 116 | 4 |
| Direct, 45 s budget | 03:27:56.941 | 03:28:33.554 timeout | — | 27,800 | 20,003 | 50 | 2 |

OTLP `codex.sampling` ended at 03:24:32.117 and resumed at 03:27:32.364 for the direct
hold. The nested gap ran from 03:25:56.439 to 03:28:56.787. Neither wait contained a
sampling span, a progress message or a polling cycle. Direct invocation was unnecessary
for this nested run. Code Mode combined the command and release in one cell, accounting for
one fewer sampling span outside the wait. Token totals reflect these individual runs.
With a 45-second budget, the timeout arrived about 40.5 seconds after launch, leaving time
for the final response. No command ran.

Separately, an isolated `CODEX_HOME` with a trusted fixture project and synthetic credentials
used App Server `thread/start`, `mcpServerStatus/list` and `mcpServer/tool/call` without a
model turn. Both the project table and the managed override produced one Canai registration.
The project credential saw ten tools and direct acquisition was denied. The managed write
credential saw twelve tools and acquired and released successfully. Repeating that call
against the blocking servlet with the only slot occupied kept one acquisition open from
03:35:18.392 to 03:38:18.408. Release succeeded at 03:38:18.414.

An offline stress check ran ten workers across three synthetic boards. Each worker raced
two acquisitions for each operation and issued duplicate releases. At limits 1, 3 and 10
the observed peaks were 1, 3 and 8. Each trial returned 3,000 distinct grants for 3,000
operations, with no remaining holders or waiters. The automated suite uses fixtures and
never starts a paid measurement.
