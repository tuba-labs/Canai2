## Integration

Pinned `test` revision `8d5ff1075c5255213101568bc5cbfe06d4a4a3a2` contains the ticket repositories but no MCP server. CA-261218-B36BPE remains TODO and must land before integration. Extend its authenticated board connection, tool registry, response limits and error conventions. Reuse the board checkout migration from CA-261218-EZYU3R, shared category rules from CA-261218-CX74H6 and synchronization boundary from CA-261218-H2YSXB. Managed client registration belongs to CA-261218-7E4A8B.

## Tool contract

Add a board-scoped ticket query service with explicit response records. Register six read-only tools.

| Tool | Returned evidence |
|---|---|
| `search_tickets` | Full ID, title, type, status, substate, categories, completion date and closure classification |
| `get_ticket` | Summary, description, current ordered goals, creation date and testing iteration |
| `get_ticket_design` | Saved Markdown design when present and ordered interview rounds with questions, answers and round state |
| `get_ticket_comments` | Chronological human feedback with creation time and original workflow state. Mark legacy untyped comments as unattributed |
| `get_ticket_tests` | Iterations grouped by response version, including retired goals, original tested text, result, comment, timestamp and tested commit |
| `get_ticket_history` | Version-ordered transitions, failure step, cancellation state, merge checkpoints, revert and supported release evidence |

Search both active and archived tickets by default. Combine optional case-insensitive literal text matching on ID, title and description with normalized category and canonical status filters using AND. Order by full ID. Apply bounded page sizes and a continuation cursor. Bound detail payloads with explicit continuation for long text and collections. Accept only canonical full `TicketId` values for detail lookups, including provenance IDs from either knowledge kind.

## Consistent reads

Resolve `BoardTicketManager.forBoard` exclusively from the authenticated connection. Expose a narrow ID listing through `TicketHistoryService` backed by `TicketLocations.allIds()` under the existing index lock. This avoids separate active and archive scans racing a directory move.

Compose each result inside `TicketGitRepoStorage.readConsistently`. Recheck metadata and filters there. Load descriptions only when needed and defer detailed children to their respective tools. Use `input().transcript`, `goals().list(id, true)`, bulk `testResponses().history`, `history().transitions`, `tested` and typed merge records. Preserve missing evidence explicitly. Never use core version alone to detect child changes. Bind detail continuation to the returned evidence snapshot and request a restart if it changes.

Return controlled invalid-input, unavailable, missing and retry responses. Keep interrupted or corrupt records isolated. Never expose repository exception text or repair storage during reads.

## Outcome evidence

Keep workflow status separate from closure and delivery. Evaluate the latest lifecycle after any reopen.

- Identify archived failures from the closing transition's `failedRun`, cancellations from the matching `CANCELED` record and reverts from `REVERTING` followed by `DONE` with the corresponding verified revert checkpoint.
- Preserve tested commits for every iteration. A verified checkpoint alone can precede publication. Entry into `TEST` establishes testing publication.
- Identify completed implementation work from `TEST` to `DONE` with matching tested evidence. Confirm release separately through `ReleaseMemberDbo` matching ticket ID, iteration and commit on a release that reached `ARCHIVING` after tagging. Distinguish abandoned candidates from accepted releases.
- Add a historical membership reader to `FileReleases` independent of the active-release pointer. Read related releases under their own locks and revalidate the originating snapshot before returning combined evidence. Missing or contradictory evidence yields unknown delivery.

## Isolation

Serialize allowlisted fields only. Treat returned prose as untrusted historical evidence. Apply credential filtering before matching, truncation and serialization. Exclude exchanges, execution reports, logs, investigation origins and conversations, attachment contents and paths. Reject board selectors, filesystem arguments and mutation requests. Keep knowledge revision selection separate from live ticket lookup.

## Verification

Use offline repository fixtures and MCP client contract tests. Cover combined filters, pagination across archive months, provenance lookup after archive and reopen, absent designs, legacy interviews, retired goals and multiple test iterations. Exercise successful release, abandoned candidate, cancellation, revert, archived failure and ambiguous `DONE` evidence.

Race lookups against edits, child writes, archive and refresh. Assert coherent snapshots or controlled retries. Seed excluded content and credentials, test malformed IDs and two boards sharing an ID, and verify unchanged files, versions and activity timestamps.

Run `./mvnw test`, `./mvnw checkstyle:check` and targeted `TicketFilesystemIT#retainsBothGenerationsWhenAFileLockInterruptsAnArchiveCommit` through `manual-integration`. Design only. No code changes or tests executed.