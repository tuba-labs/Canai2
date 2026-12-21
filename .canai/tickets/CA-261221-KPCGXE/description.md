## Purpose

Give users a historical overview of AI consumption, estimated costs and workflow performance for an individual board. Include all board-associated AI activity, including ticket execution, retries, investigations, Ask AI, draft and fact rewriting, category discovery, Dreaming and maintenance.

Statistics may start when this feature is deployed. Display when tracking began and make incomplete coverage visible.

## Dashboard

Add a Dashboard action to the board and a dedicated, responsive page following the existing ui-design conventions. Use the shared boardBackLink fragment. Preserve the existing global Metrics page and ticket statistics.

Provide time ranges from 15 minutes to one year, including 1 hour, 6 hours, 24 hours, 7 days, 30 days, 90 days and a custom range. Include the current hour. Support combined filters and breakdowns by category, harness, model, reasoning effort and work type.

Show total tokens with uncached input, cached input and output breakdowns, total tool calls, total skill activations, prompts, distinct sessions, agent work runtime, estimated USD cost and average worker queue time per ticket. Distinguish merge queues and resource waits from worker queues.

Include consumption trends, a token heatmap by weekday and hour of day, ranked tools, a separate ranking of internal Canai MCP tools, skill usage and sortable breakdowns. Show invocation failures where available. Allow users to inspect contributing executions and navigate to associated tickets where available.

Use a snapshot model. Generate the report when opened, when the user changes the selection or when they explicitly press Refresh. Display the snapshot timestamp. An idle dashboard must perform no recurring requests or recalculations. Automatic refresh is outside the initial scope.

## Collection and persistence

Use a durable, append-only JSONL log per board per UTC day, with one compact record per execution attempt. Record stable execution identity, timestamps, outcome, optional ticket and session identifiers, categories at execution time, work type, engine selection, reported measurements, historical pricing and tool and skill counts. Allow separate records for queue transitions and independent MCP calls that have no associated prompt.

Extend the existing harness observation and MCP usage paths. Ensure board attribution reaches callers that currently launch without board context, including fact rewriting and category discovery. Cover managed agent execution, reattachment after restart and investigation compaction. Exclude application-wide operations without a board association.

Use incremental token measurements when supplied. Retain enough timing detail for short reporting windows and the heatmap. Clearly distinguish completion-only reporting. Reuse existing pricing and timing semantics. Never infer missing measurements as zero or infer skill activation merely from reading a skill file.

Persist measurement data only. Exclude prompt and response bodies, commands, tool arguments, raw harness events, environment data and credentials. Preserve existing privacy boundaries. Collection failures must leave normal board operations available and make incomplete statistics detectable.

## Efficient aggregation

Maintain a disposable JSON summary alongside each daily log, using names such as `2026-12-21.jsonl` and `2026-12-21_summary.json`. Each summary contains hourly buckets, daily totals, observed combinations of filter dimensions, tool and skill counters, distinct session information, queue durations by ticket and measurement coverage.

Track the summary schema version and processed log position. Incorporate newly appended records incrementally and detect stale, replaced or truncated logs. Safely coordinate concurrent appends and summary generation. Publish complete summaries atomically and account for late measurements affecting earlier hours.

Generate missing or outdated summaries on demand. Schedule nightly maintenance and catch up after downtime using Canai's existing background scheduling and ownership mechanisms. Skip unchanged summaries.

Use summaries for complete periods and detailed records only where necessary for partial hours or recovery. Keep the current period efficient through incremental updates. Neither dashboard rendering nor startup should require scanning ticket storage or loading an entire year of individual executions into memory. No database, separate hourly files or historical ticket backfill.

## Calculation rules

Count retries separately and deduplicate repeated observations of the same execution. Count a session once across the selected period. Tickets with multiple categories contribute to each relevant category but only once to combined totals. Preserve historical category and pricing information when settings change.

Calculate average queue time from accumulated worker queue durations per distinct contributing ticket. Respect range boundaries, distinguish pauses and human waiting, and avoid double-counting resource waits already included in execution timing. Show unknown or unattributed dimensions explicitly. Store timestamps in UTC and identify the display time zone used by the heatmap.

## Decisions for review

Local per-board runtime storage outside Git is the proposed default. Whether usage history should follow a board to another installation remains open. Do not introduce remote publication without resolving that decision.

Confirm which harness events reliably identify skill activations and non-Canai tool calls. Where the harness cannot provide reliable measurements, display unavailable or partial coverage rather than fabricated counts.