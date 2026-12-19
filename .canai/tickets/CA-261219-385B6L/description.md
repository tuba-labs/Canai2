Make it possible to reuse the context of the exact Codex invocation that produced a ticket question or failure.

Codex already returns an optional thread identifier through HarnessResult. TicketHarnessRunner currently leaves the existing TicketPromptResponseDbo.sessionId field empty. Persist the supplied identifier with the write-once response, including when subsequent reply validation or repository verification fails.

Execution errors and invalid replies already reference their originating exchanges. Add an optional originating exchange reference to interview rounds when TicketStepOutcome parks a questions reply. Preserve this association through answer edits, retries, follow-up rounds, archive and reopening.

Provide a reliable lookup from a specific ticket question or failure to its originating exchange and compatible saved conversation. Validate the association against the board, ticket and execution identity. Never infer a conversation from the working directory, the most recent Codex session or an unrelated exchange.

Keep missing session identifiers and older interview records valid. This ticket supplies context for future advice and leaves ordinary workflow execution and retry behaviour unchanged.