# Codex token accounting

Canai measures each execution once. Input includes cached input. Processing the
same text again is new work, even if that text came from a previous conversation.
The cache split affects the estimated cost. Context window occupancy is separate.

## Where counting starts

- A new conversation starts at zero. A warmed repository map also starts at zero.
  Setup injects text without submitting a model turn. The first task includes
  the cost of processing that text, even though Codex resumes the prepared child.
- An investigation follow-up resumes a saved conversation. The streaming app
  server reports cumulative totals and a last model call. Canai subtracts the
  historical total once. If the server omits that notification, the first
  scoped total minus its last call can establish the starting point. Later
  calls cannot replace a missing first measurement.
- An investigation-to-ticket fork and each independent draft review inherit
  the immediate parent's total. Before command-line execution Canai reads the
  explicitly requested session's latest completed turn and byte length. It checks
  for counter resets in the last 4 MiB of that history and verifies the returned
  child's identity, parent and history boundary. For a resume it
  reads the new portion of the same session. One completed turn must reconcile
  with the command's completion, whether that reports the cumulative total or
  the already measured turn delta. Nested reviews use their direct parent's
  cumulative counters, even if Canai recorded only that parent's new work.

Only measurements leave the adapter. The session files are read locally and
remain unchanged by accounting. Missing, ambiguous or incompatible session
telemetry can leave usage unknown without losing the answer. An input or output
reset stops counting, as does a reported increase too small to include the
last model call. Already confirmed live samples can remain in dashboard
history. A missing cache count can be filled in by a matching repeat or final
report. If the cached or uncached count falls, even across a gap, or only the
cache counts disagree at completion, the split remains unknown. When a
completed execution has an unknown cache split,
the dashboard preserves input and output timestamps and applies the same
uncached rate as the execution and investigation estimates. A missing split
does not imply that the provider recorded zero cache hits.

Live samples are differences between successive totals for one execution.
Only the unsampled remainder belongs at completion. If the cache split first
becomes known at completion and cannot be allocated across the earlier samples,
the dashboard records the known total once at completion.

## Historical impact and recovery

The 48-hour investigation matched 37 draft reviews. They recorded about
181.49 million input and 570,432 output tokens. Subtracting matching parent
totals suggests about 4.60 million input and 16,160 output tokens of new work.
These estimates describe local measurements. They establish no duplicate
provider billing. Older execution details, investigation summaries, dashboard
aggregates and cost estimates based on inflated counts can remain high.

For the 14-second review on 23 December at 23:53 the verified counters were

| Measurement | Input | Cached input | Output |
| --- | ---: | ---: | ---: |
| Parent at fork | 22,529,837 | 22,043,084 | 45,668 |
| Review completion | 22,779,911 | 22,043,084 | 45,798 |
| New work | 250,074 | 0 | 130 |

A reliable correction requires the exact execution and inherited boundary,
matching counter semantics and complete measurements. The parent's current
total can include later turns. Its saved per-execution usage can exclude
earlier ancestors. Neither is a substitute for the historical boundary.
Aggregate totals alone cannot identify duplicated usage. Repricing would also
require the applicable rates and cache split. No historical records or price
snapshots are rewritten.
