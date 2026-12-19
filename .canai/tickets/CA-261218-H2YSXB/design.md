# Independent board synchronization

## Integration dependencies

Pinned `test` revision `8d5ff1075c5255213101568bc5cbfe06d4a4a3a2` still uses one checkout. Integrate after CA-261218-8YWVQV reaches `test`. Reuse its durable knowledge batches, eligibility records and publication receipts, plus these prerequisites.

- CA-261218-NNRK65 supplies independent source and `canai-board` repositories.
- CA-261218-EZYU3R migrates tickets, archives and release membership.
- CA-261218-CSZMUS supplies Product knowledge, stable IDs and review history.
- CA-261218-CX74H6 supplies Lessons and shared categories.

Expose immutable board commit IDs for revision-aware reads in CA-261218-B36BPE and CA-261218-ULYEVP.

## Sharing and retention

Choose full-fidelity Git recovery. Include ticket-owned attachment bytes, feedback uploads, exact credential-free prompt requests and responses, retry evidence and historical exchanges. Preserve existing IDs, `.gitattributes` and byte content. Request-only exchanges remain valid while execution is pending.

Every repository reader can access this history, including historical uploads and paths embedded in prompts. Record explicit acceptance of this sharing scope per remote in local registration before first publication, including migrated boards. Until accepted, continue local checkpoints and report unpublished history in Problems.

Retain published objects through ordinary Git history. Deletion removes current records without purging earlier commits. Reuse unchanged blobs and report growth. Preflight a configurable per-blob limit, initially 50 MiB. Oversized or unsafe content stays intact locally and blocks the incomplete checkpoint with an actionable Problem. Never truncate, substitute placeholders or silently omit records.

## Consistent checkpoints

- Add a board-scoped synchronization coordinator and a dedicated Git contract under `integration.git`. Schedule background work independently of `BoardTicketEngine`, testing readiness, merges and releases. Serialize publication per board and isolate failures between boards.
- Share a read/write lock across ticket storage, knowledge services and migration. Ordinary operations acquire shared access before existing repository and ticket locks. Cover complete logical transactions, including `FileReleases` pointer and membership changes and knowledge mutations with receipts.
- Signal changes after successful publication. Coalesce notifications and reconcile managed files against local HEAD on startup and periodically. Include child-only edits, moves and deletions regardless of ticket version.
- Capture a consistent generation under exclusive access. Check outstanding ticket journals, migration and knowledge recovery state. Preserve the previous committed generation for interrupted records and defer dependent changes. Validate associations before committing. Keep existing recovery procedures authoritative.
- Build an isolated Git index from validated durable records under `.canai/tickets`, `.canai/tickets_done`, `.canai/knowledge` and `active-release.yml`. Include durable staging and review records without changing knowledge eligibility. Reject unsafe paths and unexpected tracked content. Exclude leases, journals, temporary files, investigations, harness logs, credentials and machine settings.
- Commit changed trees only. Advance the local board ref conditionally and reconcile subsequent edits. Keep network operations outside storage locks. Local commits and outstanding filesystem differences survive restart without a separate volatile queue.

## Remote synchronization

1. Use `BoardBaseService.remote` for reads and `publicationRemote` for writes. Preserve existing SSH and scoped GitHub App authentication. Restrict operations to `refs/heads/canai-board` without tags.
2. Fetch and compare ancestry. Create an absent branch only against confirmed initial absence. Push local descendants against the observed remote head and verify publication. Recognize previously pushed commits after interrupted acknowledgement.
3. For remote descendants, validate the incoming tree in isolation. Recheck local HEAD, pending writes, affected execution leases and working-tree changes under exclusive access. Apply a guarded fast-forward with recoverable staging. Preserve local private files and defer unsafe updates.
4. On divergence, unexpected branch deletion or failed conditional publication, preserve both histories. Refetch after races. Report unresolved divergence for reviewed reconciliation without resetting or overwriting either side.
5. Extend `BoardTicketManager.refresh` to rebuild ticket locations, headers, knowledge catalogs, categories, review counts and storage Problems after external changes. Keep synchronization failures separately scoped through `BoardTicketProblems`. Retry transient failures with bounded backoff and clear resolved diagnostics after verification.

## Verification

- Exercise concurrent ticket edits, interview answers, archive moves, release membership and knowledge publication with fault injection. Inspect every checkpoint for complete records and excluded private files.
- Use a local bare remote and two independent board checkouts. Verify offline edits, restart before and after push, duplicate-free recovery, remote races, divergence and guarded refresh. Assert unchanged testing, deployment and ticket refs.
- Restore a fresh board and compare attachment bytes, exact exchanges, historical associations, knowledge visibility and review decisions. Cover sharing approval, oversized content and interrupted transactions.
- Run `mvnw.cmd test`, `mvnw.cmd checkstyle:check`, targeted `TicketFilesystemIT`, `InputFilesystemIT`, `GitRemoteIT` methods and new board synchronization integration tests.

Design only. No files changed or tests run.