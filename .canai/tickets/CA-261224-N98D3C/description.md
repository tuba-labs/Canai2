Investigate and correct cumulative token accounting for Codex conversation forks and resumed executions. Count each execution's new input, cached input and output tokens exactly once, including any usage incurred by processing inherited context again.

The 48-hour investigation matched 37 independent ticket draft reviews to their original drafting responses. The reviews reported approximately 181.49 million input tokens and 570,432 output tokens. Subtracting the matching parent counters produced an estimated 4.60 million new input tokens and 16,160 new output tokens. These estimates concern recorded usage, not evidence of duplicate provider billing.

A 14-second review on 23 December at 23:53 reported 22,779,911 input tokens, 22,043,084 cached input tokens and 45,798 output tokens. Its parent conversation had already accumulated 22,529,837 input tokens, exactly the same cached input count and 45,668 output tokens. The differences were 250,074 input tokens, zero additional cached input tokens and 130 output tokens.

The review used the independent draft-review fork before repository warming was introduced on 24 December. Investigation-to-ticket conversions also forked existing conversations by then. Examine both paths alongside ordinary resumed conversations and the newer warmed repository context forks.

Trace how `CodexUsage`, `CodexTurnUsage`, `CodexHarness`, `RunCounters` and `UsageCollector` interpret and pass on counters. `CodexUsage` reads reported totals directly, while `CodexTurnUsage` already subtracts a baseline for streaming. Verify when counters are cumulative or incremental and establish a reliable baseline for inherited cumulative usage. Reconcile incremental samples with completion totals without counting usage or subtracting a baseline twice.

Cover fresh conversations, nested forks, repeated independent reviews of the same parent, missing or inconsistent baseline telemetry and counter resets. Where new usage cannot be established reliably, preserve uncertainty rather than inventing measurements.

Ensure corrected usage reaches execution history, investigation usage, dashboard aggregates and estimated costs consistently. Preserve existing conversation forking, isolation, repository warming and agent behavior.

Assess the impact on historical measurements and document whether reliable reconciliation is possible. Do not rewrite historical records using speculative estimates.

Use offline fixtures with representative counter sequences and the observed regression example. No live AI calls are required for regression coverage.