Make **Depends on** a real ticket field that governs execution order. A breakdown from an investigation currently appends lines such as “Depends on CA-261218-7E4A8B” to the description. Canai can still start the dependent ticket first, pin an old checkout and fail because the prerequisite code is missing. CA-261218-ULYEVP is one example.

## Creating tickets from an investigation

- Update the LLM instructions for **Create tickets**, including the bundled `investigation-to-tickets.md`, the structured reply contract, prompt examples and upgrade guidance for existing app and board overrides. Cover a single ticket and a breakdown.
- Have the model list prerequisites first. Each proposal must supply a structured `dependsOn` array of earlier one-based proposal numbers. Use only direct prerequisites. Use `[]` for independent work. For example, after a shared foundation, two independent changes can both depend on 1, and a fourth ticket can depend on 2 and 3. Never rely on title, prose, priority or creation order.
- Show the proposed dependencies during review and let the user correct them. If a prerequisite is deselected, explain which ticket requires it and offer to include it or change the link before creation. Resolve numbers to the actual full ticket IDs allocated at registration, even after collisions, retries or a partial promotion. Never make a partially linked batch runnable.

## Ticket data and scheduling

- Persist direct dependency links as separate records with stable typed ticket IDs. Show and edit **Depends on** for To do tickets, including existing tickets. Link to prerequisites and show which are still blocking. Reject self-links, duplicates, cycles, missing targets and links across boards. Older tickets without links keep their current behavior. Offer review of recoverable legacy promotion links without interpreting arbitrary prose as scheduling instructions.
- Gate design, implementation, resume and retry. Recheck under the scheduling lock before claiming work or pinning a checkout. A prerequisite is satisfied when its verified change is present on the testing branch, including after successful completion. A Done label alone is insufficient. Waiting, failure, cancellation, a reverted change or a missing prerequisite must leave an actionable reason. Handle rework and deletion explicitly.
- Start newly unblocked work from a testing revision that contains all required changes. Detect stale pinned attempts and provide a safe refresh or restart that preserves work and history. Waiting tickets must consume no agent slots. Keep independent work eligible under existing design and implementation limits. Preserve dependency links and recompute eligibility after restart, merge or revert.

Cover the LLM prompt and schema, proposal review, registration, persistence and scheduler with offline fixtures. Include a chain, parallel siblings with a shared prerequisite, a join, invalid links, failure, retry, restart and revert.
