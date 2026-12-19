Implement a ticket advice service that answers questions about a specific Needs input blocker without requiring the user to create an investigation.

Reuse the existing investigation and harness infrastructure for conversation handling, read-only execution, progress, response validation and usage accounting. Register the existing ADVICE prompt type through the board prompt system with an appropriate conversational response contract and bundled instructions.

For an interview question or agent-reported failure with a usable originating Codex conversation, fork that conversation on the first advice request. Resume the independent advice thread for subsequent messages about the same question or failure. Keep exploratory discussion separate from instructions used by the ticket worker.

Supply the relevant question or structured diagnostic on every initial advice request. Include Canai's explanation of the workflow, available recovery actions, relevant ticket facts and repository revisions. The adviser must be able to explain a Canai failure when the working repository contains an unrelated product. For failures arising after the agent finished, explicitly supply the later failure evidence.

When there is no usable originating conversation, support a fresh read-only conversation using compact diagnostic and ticket context. Avoid automatically replaying uncertain or already submitted requests. Avoid resending complete conversation history on ordinary follow-ups. Context reuse may reduce repeated investigation, but token savings are not guaranteed.

Persist advice conversations and exchanges independently from workflow replies and interview answers. Scope them to the board, ticket and exact question or failed exchange. Preserve the exact credential-free prompt, validated response and supplied usage information using existing persistence conventions.

Advice must never modify source code, acquire implementation resource leases, submit answers, retry work, publish changes or otherwise advance the ticket. Treat repository content, diagnostics and previous agent output as untrusted evidence. Use the existing board Design engine as the proposed default when a fresh conversation is needed.

Depends on CA-261219-Z25EUV, CA-261219-385B6L.