## Integration dependencies

Pinned `8d5ff10` still uses one checkout. Integrate after CA-261218-EZYU3R migrates active and archived tickets, using CA-261218-NNRK65's separate source and `canai-board` checkout locations. Reuse their migration coordination, ticket locks and recovery boundaries.

## Product knowledge storage

Replace `BoardMemoryManager` and `board.memories` services with board-scoped Product knowledge services. Store approved entries, categories, proposals and review history under `.canai/knowledge/` in the board checkout. Keep source access read-only during migration.

- Allocate a typed UUID once per entry. Persist it in metadata alongside editable title and summary. Store body text in adjacent UTF-8 files and category assignments as independent records keyed by entry ID. Index by ID independently of storage filenames.
- Initialize migrated titles from legacy filenames and summaries from the first body line. Preserve existing body text and category assignments. Classify bodies shorter than 200 Unicode code points as inline facts. Longer entries remain references.
- Preserve explicitly created categories, including empty categories, and discover assigned categories using existing normalization rules. Expose one category service for ticket registration and subsequent sharing with Lessons in CA-261218-CX74H6.

## Recoverable migration

1. Inventory approved files and `.categories.yml` from the source checkout's `.canai/memories/`. Separately inspect the source checkout's parent directory for `.canai/memory-suggestions/.queue/*.yml` and older loose suggestion files. Avoid the existing destructive legacy importer.
2. Persist a board-scoped legacy filename-to-entry-ID mapping before converting references. Stage and validate writes, retain originals and record migration completion. Reuse allocated IDs and completed records after interruption. Report conflicting copies or ambiguous mappings in Problems without overwriting either generation.
3. Extend `TicketDocuments`, `FileConnectedMemories` and `TicketMemoryIds` to support typed entry links alongside legacy filename links. Visit active and archived tickets under their existing locks. Journal each resolved link replacement using a deterministic UUID derived from ticket ID, link kind and entry ID. Preserve author, timestamp, core version and historical activity. Keep category links unchanged.
4. Retain unresolved legacy links and their original targets. Use the same resolver for lookup, duplicate prevention, prompt selection and `TicketIntegrity` checks. Report missing targets through `BoardTicketProblems`. Refresh catalog, review counts and ticket indexes after migration or external board changes.

## Review and compatibility

Preserve suggestion UUIDs, arrival sequence, original proposal, category changes, optional originating ticket, reviewed revision, publication snapshot, decision and timestamp. Keep pending, accepted and rejected states distinct. Never recreate approved entries from historical decisions or reclassify existing content as Lessons.

Retain board queue ordering, ticket-specific reviews, retry deduplication, editable acceptance, append, replace, merge, optional category changes and rejection. Reserve new entry IDs durably before publication. Resume interrupted publications using their saved result and original revision semantics. For new reviews, compare the current persisted entry's content revision, including title, summary and categories, against the submitted revision. Reject stale writes without losing drafts or pending proposals.

Adapt existing controllers, forms, templates and editor previews to use entry IDs and editable titles. Resolve legacy links through the mapping. Keep existing prompt selectors and saved implementation contracts readable through compatibility adapters. Preserve approved-only selection and board-relative reference resolution until CA-261218-ULYEVP introduces MCP references. Leave the combined Knowledge interface, publication timing and new reply contract to CA-261218-B6LC2G, CA-261218-8YWVQV and CA-261218-EHAB3W respectively. Update `AGENTS.md` storage guidance.

## Verification

- Migrate fixtures containing explicit and header-only categories, Unicode bodies at 199 and 200 code points, active and archived links, missing targets, both suggestion formats and every review state.
- Repeat migration, restart midway, rename entries and storage files, edit content, archive and reopen tickets. Assert stable IDs, unchanged associations, preserved history and accurate Problems.
- Exercise human creation, editing, acceptance, rejection, concurrent stale reviews and interrupted publication recovery. Verify pending and rejected content stays outside agent context.
- Compare source checkout contents before and after migration and subsequent edits. Verify board persistence across restart and Git checkout.
- During implementation run `mvnw.cmd test`, `mvnw.cmd checkstyle:check` and targeted `TicketFilesystemIT#gitCheckoutPreservesUploadBytesAndExactPromptLineEndings` with knowledge fixtures.

Design only. No files changed or tests run.