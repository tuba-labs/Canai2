# Enforce ticket dependencies

## Integration baseline

Pinned checkout `c9748e0f9c0d66bafee08b818af22678b8fee719` contains the verified `test` merges for CA-261218-7E4A8B and CA-261218-ULYEVP. Use their ordering as a regression fixture. No outstanding prerequisite identified. Coordinate overlapping changes with CA-261218-3D34MZ and CA-261218-2J2QLC for investigation review, CA-261218-6AEG88 and CA-261218-ZLRSLT for scheduling and queue presentation, and CA-261218-CRDPLM for bulk actions.

## Proposal contract and review

The existing `investigation-to-tickets-v1.json` already requires unique positive integer `dependsOn` values. `PromptReply.Proposals` checks earlier positions. Preserve this compatible format. Strengthen the schema descriptions, bundled Markdown, `InvestigationRunner` conversion instructions and placeholder help. Require direct prerequisites first, `[]` for independent work and exactly one independent proposal in single-ticket mode. Include complete single and breakdown examples with arrays `[]`, `[1]`, `[1]`, `[2,3]`. Prohibit inferred ordering and generated dependency prose.

Use the existing `PromptTemplates` baseline review independently for app and board overrides. Explain the new rules, show the updated examples and offer editing or adopting the bundled instructions. Preserve custom text and inheritance. Keep structural validation mandatory regardless of overrides.

In `investigation-review.js`, show an editable **Depends on** selection of earlier numbered titles, including already promoted tickets with links. Preserve original numbers across deselection. Identify each missing prerequisite beside its dependent, offer **Include prerequisite** or link editing, and disable creation until resolved. Submit explicit arrays through `InvestigationPromotion.Selection`. Validate the entire selection server-side before writing, including duplicate proposal numbers, invalid edges, stale revisions and unavailable published targets.

## Recoverable registration

Persist the reviewed selection and its edited edges as an immutable promotion attempt with independent proposal records before creating tickets. Assign stable receipt UUIDs. Process proposals in numerical order, resolving edges from previously allocated full `TicketId` values. Remove the description suffix.

Extend `TicketGitRepoStorage.register` to stage the origin, dependency records and pending batch identity alongside existing children in the initial `TicketWrite`. Record the actual allocated ID after collision handling. On retry, reconcile pending receipts against matching investigation and receipt UUIDs across active and archived tickets, including a crash after publication but before receipt update. Reject ambiguous or conflicting matches. Reuse existing tickets and uploads.

Keep every new member unready and ineligible until all selected tickets, origins and reviewed edges have been verified. Publish one atomic batch completion record in the board checkout and include its directory in `BoardTree` synchronization. Gate editing, deletion, Ready actions and scheduling on completion. Expose interrupted batches for resumption. Completed tickets remain usable independently of investigation retention.

## Ticket storage and editing

Add `TicketDependencyDbo` implementing `TicketChild`, with typed owner and prerequisite IDs and a stable UUID derived from both. Register `dependencies/{uuid}/metadata.yml` through `TicketDocuments`. Provide a focused repository and graph service through `BoardTicketManager.forBoard`. Keep collections out of `TicketDbo`.

Include sorted links in `Children.revision`, registration and version-checked editor transactions. Validate the proposed graph against active and archived implementation tickets on the same board. Reject self-links, duplicates, missing targets, foreign boards and cycles, returning the offending path. Serialize graph mutations and deletion checks. Refuse deletion of referenced prerequisites and list their dependents. Report corrupt or externally missing links in Problems and block affected work.

Add a compact, aligned **Depends on** row to the existing ticket editor with searchable IDs and titles, linked prerequisites and individual blocking reasons. Allow changes in To do, preserve selections through rewrite and validation, and show read-only links elsewhere. Surface blocking reasons on board cards without changing lifecycle status or clearing Ready.

Missing dependency directories mean no links. Offer explicit import for legacy proposals only when stored proposal numbers, published receipts and ticket origins agree. Preview the recovered links and validate them on confirmation. Never parse descriptions or modify historical text automatically.

## Eligibility and checkout safety

Share one dependency evaluator between board presentation, `BoardTicketQueue`, `TicketWorkers` and `BoardTicketWorkflow`. Traverse the prerequisite closure once per snapshot, deduplicating shared ancestors.

A prerequisite qualifies in `TEST` after verified publication, or in `DONE` with `TicketLifecycle` evidence of successful completion. Require the latest `store.tested(id, responseVersion)` checkpoint targeting the configured testing branch, with its verified merge reachable from the freshly fetched testing tip. Check recorded reversals explicitly because reverted merges remain ancestors. Detect external rollback through Git tree comparison of the verified change against the current tip. Block inconclusive evidence for review.

Failed manual tests, correction or revert in progress, cancellation, archived failure, missing evidence and unavailable Git each produce a specific reason and recovery action. Rework invalidates prior eligibility until the replacement merge is verified. Preserve cancellation and revert cleanup paths.

Filter blocked candidates before worker allocation, including skip-design, answered interviews, retry and expired-lease recovery. Preserve existing priority, fairness and parallelism. Refresh Git evidence outside the engine monitor and ticket locks. Under a shared board scheduling lock, recheck graph, lifecycle, ticket version and testing revision before lease claim and again before starting or resuming the step and pinning source. Coordinate graph changes, testing publication and reverts with this lock. Release a raced claim without consuming answers or retries. Recheck before publishing dependent work.

Pass the exact validated testing commit to `TicketWorkspace`. Inspect existing base, head and rework pins before reuse. If required changes are absent, park the attempt with **Refresh from testing**. Require an idle, version-matched ticket. Preserve the previous workspace, refs, exchanges, answers and design. Create a fresh attempt from verified testing, bringing forward existing implementation commits through guarded Git rework. Leave dirty or conflicting work intact for explicit resolution. Scope saved-reply reuse and hooks to the new attempt. Recompute eligibility after restart, board refresh, merge, correction and revert.

## Verification

Extend offline `PromptContractsTest`, `PromptUpgradeTest`, `InvestigationControllerTest`, ticket persistence and MVC tests, and `BoardTicketEngineTest` with fixture harnesses and Git doubles. Cover single and breakdown replies, malformed arrays, deselection and correction, collisions, interrupted promotion and replay, concurrent cyclic edits, legacy import, archive/reopen and deletion.

Assert A → B → C cannot claim or pin early. Verify parallel siblings share A, a join waits for both, and unrelated work uses available slots. Exercise failure, cancellation, retry, restart, stale pins, competing publication and revert with retained ancestry. Assert exact checkout commits, preserved history and zero harness calls while blocked.

Run `./mvnw test`, `./mvnw checkstyle:check` and targeted `GitMergeIT`, `GitTicketWorkspaceIT` and `GitBoardHistoryIT` methods during implementation. Design only. No files changed or tests run.