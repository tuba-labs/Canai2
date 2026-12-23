Approving a knowledge category merge can repeatedly fail with “The board is busy. Try again.” In the reported case, approximately ten attempts failed before the merge eventually succeeded.

`CategoryConsolidation.decide()` acquires the knowledge catalog lock and requests an exclusive board checkpoint. `TicketBoard.checkpoint()` uses `tryLock()`, so unrelated ticket reads and writes can immediately prevent the decision. A lengthy ticket integrity scan can sustain this contention across multiple attempts. The exact operation responsible for the reported incident is unknown.

Allow category merge decisions to proceed during unrelated ticket activity without requiring repeated manual attempts. Address the underlying synchronization scope so that prolonged unrelated activity does not prevent progress.

Category deletion already supports unrelated ticket activity following the changes in CA-261222-4SURGJ. Account for the additional requirements of category consolidation, which validates reviewed evidence including ticket associations across active and archived tickets.

Preserve protection against stale proposals, concurrent changes to relevant evidence, competing decisions, incomplete board synchronization and deadlocks. Retain existing merge semantics, including survivor selection, instruction conflict resolution, aliases, historical ticket associations, rejection suppression and interrupted merge recovery.

Keep the change scoped to category consolidation. Leave category deletion, discovery behaviour and unrelated board operations unchanged. Include deterministic concurrency regression tests.