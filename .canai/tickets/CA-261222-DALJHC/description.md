## Problem

Ticket CA-261222-TWNNZ7 was marked as having an invalid AI reply because a Product knowledge entry changed while implementation was running. The implementation had already reached the testing branch, but the revision mismatch prevented the ticket from entering testing.

## Required behaviour

AI must always be allowed to rewrite an existing knowledge entry even when someone else has rewritten it since the AI received its context. This applies to both Product knowledge and Lessons, regardless of whether the intervening edit came from a human or another AI run.

A revision mismatch alone must never invalidate an otherwise valid reply, interrupt publication, prevent handoff to testing or require another AI invocation.

- Resolve updates against the current entry using its stable ID and accept the proposed rewrite even when its content differs from the intervening edit.
- Preserve the proposed rewrite through the existing publication workflow. Do not silently discard it because the entry changed.
- Continue submitting Product knowledge rewrites for human review. Existing approved content remains active until a human accepts the proposal.
- Continue publishing Lesson rewrites through the existing automatic publication workflow.
- Apply the same behaviour during initial reply validation, subsequent validation of staged knowledge and final publication.

## Scope and safeguards

The current revision comparison in `KnowledgePlan.validateTargets` is shared by Product knowledge and Lessons. Remove revision mismatch as a reason to reject an AI rewrite while retaining the existing checks for missing targets, incorrect entry kinds, invalid category assignments and prohibited reuse of rejected proposals.

Preserve existing human editing and approval safeguards, knowledge history, stable entry identities and duplicate publication protection. Keep the original prompt context and revision evidence available for historical inspection.

Add regression coverage for concurrent changes during implementation and between validation and publication. This ticket addresses future workflow behaviour and does not require modifying historical ticket records.