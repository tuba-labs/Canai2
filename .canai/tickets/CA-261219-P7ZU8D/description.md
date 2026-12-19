Extend the Agent time section in the ticket view to show token consumption and estimated USD costs for the entire ticket and each individual agent run.

Canai already captures and persists input, cached input and output token counts when Codex supplies them. The existing pricing calculation applies separate rates to these token types, and the manual testing card exposes a breakdown in its price tooltip. Make this information directly accessible in the ticket view so users can understand consumption and verify estimates.

Show a breakdown with token counts and estimated costs for uncached input, cached input and output, followed by totals. Calculate uncached input by subtracting cached input from total input to avoid double counting. Include the breakdown in the existing expandable per-run presentation and preserve the timing information.

Separate token aggregation from pricing so reported usage remains visible even when model rates are unavailable. Use the actual engine reported for each exchange where available, falling back to the requested engine, and reuse the existing model pricing and cost calculation logic. Include retries and historical exchanges with recorded usage, including exchanges without timing data.

Clearly distinguish missing usage from zero consumption. When cache counts are unavailable, retain the existing uncached pricing assumption and disclose it. Mark incomplete cost estimates as partial and show unavailable pricing explicitly when no estimate can be calculated. Identify estimates as based on current configured rates.

Keep the ticket view and manual testing card consistent. Follow the existing UI design conventions and use the ui-design skill. Reuse persisted prompt response telemetry without introducing duplicate storage or requiring migration. Historical rate snapshots, changes to provider billing and reconstruction of missing historical telemetry are outside this ticket's scope.