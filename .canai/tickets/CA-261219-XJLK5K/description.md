Make it possible to inspect every saved AI exchange associated with a ticket after the fact, understand what Canai sent and received, and see how much each exchange cost.

## Ticket view

Introduce two tabs directly below the existing ticket header on saved tickets.

- Ticket — the existing ticket view, selected by default.
- AI history (N) — the number of recorded exchanges and their complete history.

Keep the ticket header visible across both tabs. Preserve unsaved edits when switching tabs. Make the history available throughout the ticket lifecycle, including completed and archived tickets. Follow the ui-design skill and existing application styling.

## Exchange history

Show a chronological list of exchanges with a summary of total estimated cost, exchange count and token consumption. Each row should identify the time, workflow step, model, duration, outcome and estimated cost where available.

Allow each exchange to be expanded to inspect:

- The complete saved request, including rendered prompt context.
- The complete raw reply, including malformed replies that failed validation.
- Requested and actual engine information, reasoning effort and timing when available.
- Input, cached input and output token counts, with their cost breakdown.
- Recorded failures, diagnostics and retry relationships.

Provide copy and download actions for the request and response. Load the full message bodies on demand so long histories do not make the ordinary ticket view expensive. Present saved content as untrusted text and preserve its original formatting.

## Storage and pricing

Reuse the existing TicketPromptService, ticket response service and persisted exchange records. TicketDocuments already defines separate request and response text and metadata files. Avoid duplicating these messages in another log. Preserve existing exchange identifiers, write-once response semantics and ticket transaction boundaries.

Extend the existing pricing calculation in TicketCostEstimator to support individual exchanges and consistent ticket totals. Persist an optional pricing snapshot with new responses when usage and pricing are available, recording the applicable input, cached input and output rates and the calculated USD estimate. Historical estimates must remain stable when configured prices change.

For older exchanges without snapshots, calculate a retrospective estimate using available usage and current pricing, clearly identifying it as such. Keep legacy records readable without requiring migration. Distinguish missing pricing or usage from zero cost. Mark incomplete totals and disclose when cached input is unknown and treated as uncached. Retain sufficient precision for small individual costs and aggregate before rounding totals.

## Scope

An exchange is one Canai request to the coding agent and its recorded outcome. Include separate attempts and retries, even when unsuccessful. A request without a recorded response must remain inspectable.

The initial scope is ticket history. Internal agent model calls, tool traces, verbose execution logs and investigation history are excluded. Whether deeper agent-level visibility is needed remains an open question. Do not capture credentials, authentication data, environment variables or raw harness events in ticket history. Costs are estimates based on reported usage and configured pricing, not guaranteed provider billing amounts.

## Verification

Cover history presentation, persisted pricing snapshots, legacy fallback, retries, missing telemetry and safe rendering with automated tests. Exercise the relevant ticket HTTP integration tests and run the standard unit and style checks.