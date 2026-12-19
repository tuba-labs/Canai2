# Publish knowledge after integration

## Dependencies

Pinned `8d5ff10` still submits `proposedMemories` directly from `TicketImplementation`. Integrate after CA-261218-CX74H6 reaches `test`. Reuse its Lesson service and shared categories, CA-261218-CSZMUS's Product knowledge and review services, and the separate board checkout from CA-261218-NNRK65 and CA-261218-EZYU3R.

## Durable staging

- Replace immediate submission in `TicketImplementation.apply` with a staging service accepting validated Product knowledge proposals and Lessons. Adapt existing implementation replies through the legacy mapping. CA-261218-EHAB3W owns the new structured reply contract.
- Register typed ticket child records in `TicketDocuments` for batches and individual operations. Persist ticket ID, implementation exchange UUID, source commit returned by `git.publish`, operation kind, stable target or allocated entry ID, expected revision and category changes. Store free-form text separately.
- Add an optional implementation exchange reference to `TicketMergeDbo`, distinct from `reworkExchange`. Journal staging, the merge checkpoint and transition to `MERGING` together through `beginIntegration`. Preserve compatibility with older checkpoints.
- Keep staged content outside catalogs, category discovery, review queues, counts and agent context. Rework replaces the active batch reference, including when the corrected reply contains no knowledge. Retain superseded records for investigation.

## Eligibility and publication

1. Preserve `TicketMergePlan` verification and publication against the configured testing branch. A verified checkpoint alone cannot authorize publication. Reuse existing Git recovery when the remote already contains the verified merge.
2. After successful publication, extend `beginManualTest` to journal eligibility alongside the tested iteration and `TEST` transition. Require matching ticket, implementation exchange, source commit, merge inputs and verified head. Record the iteration and merge commit. Exclude release and revert operations.
3. Immediately process eligible batches through a board-scoped publisher after releasing integration locks. Publish Lessons automatically and enqueue Product knowledge proposals for human review. Preserve existing acceptance, rejection and stale-review checks. Human-authored entries bypass staging.
4. Persist stable operation identities derived from ticket, source, kind and canonical proposal content. Reuse allocated IDs and durable publication receipts across exchange retries. Check existing decisions and receipts before writing. Commit each catalog mutation with its receipt so replay cannot duplicate entries, reopen reviews or resurrect edited or deleted Lessons. Recheck update revisions and report conflicts in Problems.
5. Retry unfinished eligible operations after restart and periodically, including archived tickets. Use the persisted tested iteration as evidence, independent of current ticket status. Keep catalog failures and pending reviews outside testing and release readiness checks. Coordinate completed records with CA-261218-H2YSXB's board synchronization.

## Provenance and reverts

Expose originating ticket, implementation exchange, full source commit and verified testing merge through proposal history and Lesson inspection. The verified merge retains the source commit as a parent.

Proposed revert policy: retain published knowledge and human decisions. Record the successful revert commit against affected iterations and flag their provenance for reassessment. Leave subsequent editing, rejection or deletion explicit. Failed reverts change nothing.

## Verification

- Extend `BoardTicketEngineTest` to assert zero visibility before publication, after verification or push failure, during conflict rework and after unpublished cancellation. Verify only the corrected batch becomes eligible.
- Inject interruptions after Git publication, after the `TEST` transaction and between catalog writes. Restart and replay with identical and new exchange IDs. Assert one proposal or Lesson per operation, preserved decisions and correct provenance.
- Verify automatic Lesson visibility, approved-only Product knowledge context, independent human edits, stale-update protection, archive recovery, revert annotations and release completion with pending reviews.
- Run `mvnw.cmd test`, `mvnw.cmd checkstyle:check` and targeted `GitMergeIT#publishesOnlyVerifiedCommitsAndCanRecoverAfterAnAtomicRelease` and `GitMergeIT#reworkRetainsBothHistoriesAndPublishesThroughNormalVerification`.

Design only. No files changed or tests run.