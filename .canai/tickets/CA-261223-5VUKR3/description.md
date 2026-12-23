Replace the live app-level Metrics view with a historical view backed exclusively by the data already persisted for the board dashboard. This makes measurements available across application restarts and removes the need for continuous browser polling.

## Historical measurements

- Reuse `ResourceHistory` for machine-wide CPU, physical memory, running agents, occupied resource leases and agents waiting for resources. Show averages and observed peaks for the selected period.
- Aggregate persisted `UsageHistory` across all boards for token totals and trends. Include input, cached input and output where reported. Present historical interval totals instead of rolling tokens per minute.
- Reuse the dashboard's historical period selection, retention and coverage semantics. Resource history provides minute summaries for 30 days and hourly summaries for up to one year.
- Count machine-wide measurements once, independently of the number of boards. Clearly distinguish machine-wide resource consumption from Canai's aggregated token usage.

## Interaction

Load a snapshot when Metrics opens, when the selected period changes and when the user presses **Refresh**. Show when the snapshot was taken. Keep the page unchanged while idle, with no automatic polling or background refresh requests.

Make missing, partial and unavailable history visible. Preserve gaps in measurements and distinguish unavailable values from measured zeroes. Allow failed requests to be retried manually.

Follow the existing settings UI design and reuse dashboard presentation where appropriate.

## Scope

Remove live-only readings, the rolling tokens-per-minute presentation and recent client IPs from the Metrics page. Do not introduce additional persistence or a separate live mode. Preserve background resource sampling, existing history collection and the board dashboard's behaviour.