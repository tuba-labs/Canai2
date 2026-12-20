## Purpose

Give Canai an opportunity to learn from the collective experience of a board during idle periods. Dreaming should improve the accuracy, relevance and usefulness of Product knowledge and Lessons while preserving human control over product decisions.

## Scheduling

Add a Dreaming section to board settings following the existing settings design. Allow users to enable dreaming, configure a daily time window with a suggested default of 02:00–05:00, and configure automatic approval. Make the applicable time zone clear.

Run dreaming as a dedicated background maintenance job using the existing scheduling and restart admission mechanisms. Only start when no tickets are running. Give incoming ticket work priority, prevent overlapping dreams and allow interrupted work to resume safely.

## Dreaming process

Use a dedicated configurable prompt and structured response contract. Give the agent read-only access to the relevant repository and board evidence. Canai validates and applies the resulting proposals through its knowledge services.

Each dream should perform four activities.

- **Verify** existing Product knowledge and Lessons against current product behaviour, source code, tests and recorded decisions.
- **Consolidate** duplicate, overlapping or contradictory entries.
- **Learn** from completed tickets, implementation exchanges, human test feedback and recurring mistakes across tickets. Suggest durable new Product knowledge and Lessons where appropriate.
- **Forget** obsolete entries by proposing their removal, with supporting evidence and an explanation.

Maintain a persistent checkpoint per board containing the last successfully processed testing commit and board history revision. Establish an initial baseline and subsequently process new evidence incrementally. Track when individual entries were last checked and prioritise overdue entries within a bounded review budget. Avoid repeatedly analysing unchanged history or generating duplicate proposals. Skip unnecessary agent invocations when there is no new evidence or overdue verification work.

## Review and automatic approval

Add an **Auto-approve dream changes** flag, defaulting to false for new and existing boards.

With automatic approval disabled, present dream proposals for human acceptance or rejection. Removing Product knowledge requires explicit human intervention by default.

With automatic approval enabled, automatically apply validated, evidence-backed changes. Preserve recoverable history for removed and consolidated entries. The proposed safeguard for human review is to retain explicit confirmation for removing approved Product knowledge even when automatic approval is enabled. Whether the flag should also permit these removals remains an open decision.

A disagreement between approved Product knowledge and the implementation may indicate a product regression. Report such discrepancies separately for human investigation instead of automatically rewriting the intended behaviour. Lessons remain advisory and cannot override approved Product knowledge or human instructions.

Extend the existing knowledge proposal and review mechanisms to support dream findings, including removal proposals. Preserve stable entry identities, check revisions before applying changes and retain historical ticket references. Leave ordinary ticket knowledge publication behaviour unchanged.

## Dream history and Development log

Provide a readable dream report showing what was examined, proposed, automatically approved, rejected or left for human review, with reasons and supporting evidence.

Record automatically approved changes in the Development log, identifying them as Dreaming activity and showing when and why each change was made. Support entries independent of implementation tickets. Retain local history regardless of publishing settings and respect existing publishing consent. Public summaries must exclude private knowledge content, prompts, credentials and sensitive ticket evidence.

Keep execution, review and logging recoverable across failures and restarts. Advance checkpoints only after the corresponding work has been successfully recorded.