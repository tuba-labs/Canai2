# Lessons and shared knowledge categories

## Integration dependencies

Pinned `8d5ff10` still uses filename-based memories in the source checkout. Integrate after CA-261218-CSZMUS reaches `test`. Reuse its Product knowledge services, shared category service and `.canai/knowledge/` storage in the dedicated board checkout established by CA-261218-NNRK65 and CA-261218-EZYU3R.

## Lesson storage and service

- Add a board-scoped `LessonService` with create, find, list, filter by category, update and delete operations. Allocate a typed UUID once per lesson. Keep identity independent of content and filenames.
- Store each lesson under `.canai/knowledge/lessons/{id}/`. Persist `LessonDbo` metadata in `metadata.yml`, body in UTF-8 `body.md` and category associations as independent child records keyed by lesson ID and normalized category identity.
- Require a nonblank summary and body. Persist available originating `TicketId`, implementation exchange UUID and source commit. Validate commit IDs with `MergeRefs.validCommit`. Preserve original provenance across edits and ticket archival.
- Reuse repository path safeguards and recoverable publication patterns. Serialize mutations per board, publish lesson content and associations together, and update caches only after success. Delete only the selected lesson and its associations. Extend board refresh to reload Lessons and categories after external changes.

## Shared category catalog

Extend the category service introduced by CA-261218-CSZMUS. Return one deterministically sorted union of explicitly saved categories, approved Product knowledge assignments and published Lesson assignments.

- Centralize existing `MemoryCategoryName` validation, NFKC normalization, whitespace handling and locale-independent comparison. Deduplicate by normalized key, preferring explicitly saved display names.
- Persist explicit creation even when an equivalent category was previously discovered through an entry. Retain explicit categories indefinitely. Remove discovery-only categories from the catalog when their last knowledge association disappears.
- Use the same service for both knowledge kinds, ticket registration and editing, category creation, prompt category choices and `TicketIntegrity`. Resolve existing ticket links by normalized key without rewriting their stored names or UUIDs. Preserve unresolved links and report them in Problems.

## Authority and workflow

Lessons remain advisory regardless of length. Exclude them from Product knowledge facts, direct entry associations, review queues, counts and decision history. Never convert existing entries or rejected proposals automatically.

Expose mutations through Canai services. CA-261218-8YWVQV owns automatic publication after verified testing merges. CA-261218-EHAB3W owns structured AI submissions. Leave the Knowledge interface, MCP access and prompt rendering to CA-261218-B6LC2G, CA-261218-B36BPE and CA-261218-ULYEVP respectively.

## Verification

- Exercise CRUD across restart, preserving ID, exact body, categories and optional provenance. Verify failed writes preserve the previous state and separate boards remain isolated.
- Compare category choices across both services and ticket registration. Cover explicit empty categories, lesson-only categories, equivalent Unicode and case variants, reassignment, deletion and refresh.
- Snapshot Product knowledge, review history, unrelated Lessons, tickets and source checkout before Lesson mutations. Assert unchanged contents afterward, including unresolved ticket links.
- Run `mvnw.cmd test`, `mvnw.cmd checkstyle:check` and targeted `TicketFilesystemIT#gitCheckoutPreservesUploadBytesAndExactPromptLineEndings` extended with Lesson fixtures.

Design only. No files changed or tests run.