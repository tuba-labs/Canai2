# Machine resources on the Dashboard and Metrics

The Dashboard reads one machine-wide history for the selected UTC period, even when
the board has no executions. CPU and physical memory include other applications.
Running agents, occupied resource leases and agents waiting for leases cover Canai
across boards. Board filters and CSV export remain specific to board usage.

The background sampler supplies a reading every five seconds while Canai is active.
For CPU and memory, percentages use capacity at sampling time. Memory uses the same
GB unit as Metrics (2³⁰ bytes). Averages weight each valid reading equally. Peaks are
observed maxima for each measure, so the absolute and percentage peaks can occur at
different times if capacity changes. CPU saturation is the share of valid CPU samples
using at least 90% of available logical cores.

Ranges within the last 30 days use minute summaries. Earlier ranges use hourly
summaries up to one calendar year back. The Dashboard groups those summaries into
wider UTC bars for long periods. A summary containing readings outside the requested
range or retention window is omitted because its peak cannot be split accurately.
This can leave a gap at an edge, particularly for short historical custom ranges.
Blank bars have no valid samples. Partial coverage reflects fewer observations than
expected at five-second intervals. Missing samples do not lower averages.

## Retained size

ResourceStoreTest fills both runtime files with serialized summaries containing
different loads and activity counts. It measures file lengths and checks them again
after wrapping each ring 36 times. Each fixed-length slot uses 164 bytes for two
timestamps, a saturation count, seven count/sum/peak triples and a checksum.

| Runtime file | Slots including boundary | Bytes |
| --- | ---: | ---: |
| resource-minutes-v1.bin | 43,201 | 7,084,964 |
| resource-hours-v1.bin | 8,785 | 1,440,740 |
| Total | 51,986 | 8,525,704 |

Continuous operation uses at most 8.53 MB of file content (about 8.13 MiB), plus
filesystem overhead, independent of board count. The hour file accommodates a leap
year. Slots are reused in place. Expiration is logical, so skipped slots after
downtime can retain old bytes until overwritten. Absolute timestamps and the
rolling cutoff prevent their use. A checksum failure leaves a gap in that slot.

## App-level Metrics

Metrics reads the same resource history once for the selected period. It combines
local token measurements across all persisted board histories. Each hourly or
daily total counts input (including cached input) plus output. Missing reports
leave gaps, and partial cache counts include only reported values.

See [Codex token accounting](codex-token-usage.md) for how saved conversations
affect new measurements and what can be recovered from older records.

Both pages load on open, period change or Refresh. The snapshot time is in UTC.
Collection continues when the pages are closed and history survives restarts.
