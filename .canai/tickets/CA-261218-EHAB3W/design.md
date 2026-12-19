## Integration dependencies

Pinned `8d5ff10` still uses implementation-v4 and submits suggestions before integration. Integrate after CA-261218-ULYEVP supplies revision-pinned knowledge context and MCP access. Reuse its prerequisite contracts from CA-261218-CSZMUS for stable Product knowledge IDs and migrated reviews, CA-261218-CX74H6 for Lessons and shared categories, and CA-261218-8YWVQV for durable staging and publication. These services are absent from the pinned checkout.

## Reply contract

Add `implementation-v5.json` and select it in `PromptContracts` for both implementation prompt types. Require `outcome: implemented`, nonblank `summary`, `proposedProductKnowledge` and `lessons`. Both arrays accept zero or more typed operations.

- `create` requires summary, content and categories. Canai allocates and persists the stable ID.
- `update` requires `entryId`, summary, content, `addCategories` and `removeCategories`. Supply the proposed complete replacement text. Empty category changes preserve assignments.

Use closed schemas, typed immutable replies and the shared category validators. Reject filenames, caller-assigned create IDs, unknown operations, blank text, duplicate items or targets, normalized duplicate categories and overlapping additions/removals. Retain the existing questions and failure schemas unchanged.

## Agent guidance

Update `implementation.md`, `implementation-resume.md` and contract examples together. Require checking supplied context and searching MCP before creating entries. Prefer updating an existing ID. Skip duplicates, temporary details and ticket summaries. Return empty arrays when appropriate. Never edit catalogs directly.

Product knowledge describes durable human-facing behaviour and rationale, such as preserving board filters across refreshes. Lessons describe reusable engineering techniques, such as testing refresh races with a controllable clock. One discovery may justify distinct entries in both. Lessons remain advisory, subordinate to human instructions and approved Product knowledge. Explicitly prohibit recasting rejected proposals as Lessons. Preserve template override upgrade handling.

## Validation and publication

Validate the entire batch before publishing the ticket branch. Resolve update IDs against the invocation's board knowledge revision and expected kind. Route invalid replies through the existing invalid-exchange recovery path. Keep catalog checks separate from historical reply parsing.

In `TicketImplementation`, pass validated changes through the dependency's staging service with ticket ID, implementation exchange UUID and published source commit. Stage alongside `beginIntegration`. Reuse its durable identities, duplicate detection and review history across replay and new-exchange retries. Preserve previous decisions and reject matching rejected product content submitted as a Lesson. Recheck target revisions before publication to prevent stale overwrites or partial application.

Only the matching verified testing merge through `TicketIntegration` and `beginManualTest` makes proposals reviewable and publishes Lessons automatically. Product knowledge enters agent context after acceptance. Failed, canceled and superseded attempts publish nothing. Empty batches and parked outcomes retain ordinary workflow behaviour.

## Compatibility and verification

Register v4 alongside v1–v3 in `forSavedWorkflow`. Preserve original schemas, both saved prompt formats, v1 implicit creates, legacy goal fields and v3 summary-only replies. Adapt legacy filename proposals through migrated Product knowledge mappings and existing review identities. Preserve saved summaries and resume progress.

Extend `PromptContractsTest`, `BoardPromptServiceTest` and `BoardTicketEngineTest` with fixture replies covering both prompts, create/update combinations, empty batches, invalid mixed batches, stale targets, merge visibility, rejection, restart, retry, rework, saved v1–v4 recovery and unchanged Needs input/failure handling. Update current-version demo and report fixtures. Run `mvnw.cmd test`, `mvnw.cmd checkstyle:check` and targeted `GitMergeIT#reworkRetainsBothHistoriesAndPublishesThroughNormalVerification`.

Design only. Checkout inspected, no files changed or tests run.