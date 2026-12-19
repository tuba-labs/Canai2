# Board-owned ticket storage

Verified HEAD and `refs/canai/base` at `8d5ff1075c5255213101568bc5cbfe06d4a4a3a2`.

## Integration dependency

CA-261218-NNRK65 must land first. Its design introduces `BoardBaseService.sourceCheckoutDirectory` and `boardCheckoutDirectory`. Neither exists at the pinned revision. Coordinate integration against those accessors while preserving the ticket workspace pin.

## Storage ownership

- Cache one `TicketGitRepoStorage` per resolved board checkout in `BoardTicketManager`. Root `TicketBoard` and `TicketFiles` there using `CanaiDirectory.NAME`. Preserve typed repositories, document formats, ID reservations, locks, version checks, activity and transaction boundaries.
- Store active tickets, monthly archives and `active-release.yml` together. Keep `.ticket-work`, `.ticket-leases` and migration staging Git-ignored through `RepositoryFiles.prepareIgnoredDirectory`.
- Refresh ticket locations, headers and storage Problems after board changes or recovery. Keep source refresh independent. Update `AGENTS.md` and `implplan.md` with ownership and recovery instructions.

## Recoverable migration

1. Serialize migration per registration before exposing its store to requests or workers. Inventory both checkouts by full ticket ID across active and archived locations. Validate directory identity, completion month and safe paths. Inspect both transaction directories and execution leases. Defer tickets with unfinished writes or live workers.
2. Copy complete ticket directories into private staging on the destination filesystem. Preserve relative paths, `.gitattributes`, timestamps and raw bytes, including all child records, designs, uploads, exchanges, merge evidence and release membership. Avoid lifecycle saves during import.
3. Record migration state in private per-ticket DBOs under the registration, outside Git. Compare sorted relative paths and content digests. Recheck source stability, publish verified trees through non-replacing directory moves, then verify and record completion. Accept identical existing copies at the same location. Preserve divergent copies, duplicate IDs and location mismatches for manual resolution.
4. Publish the active release pointer after verifying its candidate and member records. Block release processing when membership or pointer ownership remains ambiguous.
5. Resume interrupted imports from recorded state. Recognize publication completed before its receipt was written. Retain originals as recovery copies pending reviewed cleanup. Completed receipts prevent stale source copies from resurrecting deleted tickets or conflicting with subsequent board edits and archive moves.

Report affected IDs, locations and recovery steps through `BoardTicketProblems`. Reserve unresolved IDs against allocation and exclude them from execution. Keep unrelated tickets usable. Retry after repair and refresh. Never fall back to source-backed writes.

## Execution and attachments

- Route workspace creation, publication, branch checks, cancellation, merges, reverts and releases through the source checkout. Preserve existing authentication and Git protections.
- Supply the board data root as `operation.boardCheckout` in design, implementation and resumed work. Keep attachment paths checkout-relative and resolve them through `FileAttachments` using ticket and attachment IDs, including feedback uploads and archived tickets.
- Keep rewrite execution read-only in source. Resolve retained saved attachments to validated absolute board paths before rendering. Preserve browser-only upload references and existing snapshot checks.
- Supply a separate `operation.memoryCheckout` for source-backed memory references until CA-261218-CSZMUS migrates the catalog. Update prompt variables, bundled instructions and placeholder help through existing override review. Leave settings, prompt storage and investigations unchanged.
- Preserve `finishDesign`, lease release and separately scheduled implementation using the same pinned workspace. Board Git synchronization belongs to CA-261218-H2YSXB.

## Verification

- Extend fixtures with distinct source and board roots. Test complete migration, identical and conflicting copies, interruption before and after publication, pending journals, active leases, release recovery, restart and subsequent deletion or archival.
- Exercise registration, edits, interviews, feedback, testing, archive and reopen. Assert source files remain unchanged. Use fixture harnesses to read actual attachment bytes across design, separately scheduled implementation, resume and rewrite while testing advances.
- Run `mvnw.cmd test` and `mvnw.cmd checkstyle:check`. Target `TicketFilesystemIT` archive recovery, deletion and Git byte-preservation methods, `InputFilesystemIT` interrupted submission, and `GitMergeIT` pinned workspace, refresh and atomic release checks against separate checkouts. Verify private files remain absent from Git.

Design only. No files changed or tests executed.