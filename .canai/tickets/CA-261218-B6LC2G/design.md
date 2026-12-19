# Knowledge interface

## Integration dependencies

Pinned `8d5ff10` still uses filename-based Memories. Integrate after CA-261218-CX74H6 reaches `test`. Reuse its `LessonService` and shared category catalog, plus CA-261218-CSZMUS’s stable Product knowledge IDs, legacy filename mapping and review services. Both depend on the dedicated board checkout from CA-261218-NNRK65 and CA-261218-EZYU3R.

Keep publication timing in CA-261218-8YWVQV and structured AI submissions in CA-261218-EHAB3W. Display published lessons and eligible proposals through board services.

## Navigation and layout

Replace the board’s Memories link with **Knowledge** at `/r/{id}/knowledge`. Default to Product knowledge. Provide two primary navigation links with `aria-current` and concise guidance.

- **Product knowledge** — Human-approved product behaviour, rules and decisions. AI suggestions require approval.
- **Lessons** — Automatically recorded engineering advice for future agents. Lessons cannot override Product knowledge or human instructions.

Reuse `layout :: boardBackLink` before the heading at the shared left gutter. Follow the ui-design skill with compact settings sections, aligned label/control columns, inline help and subtle separators. Stack lists, editors and comparison panes on narrow screens.

## Product knowledge

Adapt `MemoryController`, `NewMemoryController`, `MemoryPage`, their Thymeleaf fragments and editor JavaScript into focused Knowledge HTTP components.

- Keep Entries, Proposed and History within Product knowledge. Select entries by stable ID. Support creation and editing of title, summary, categories and body. Retain live Fact/Reference previews and the 200-code-point boundary.
- Reuse one review fragment for the ordered board queue and individual TEST ticket proposals. Preserve editable results, append, replace, manual merge, optional category changes, rejection, missing-target warnings, stale-review protection and interrupted-save recovery.
- Preserve drafts after errors. Show original proposals, accepted results, category changes, decisions, timestamps and originating tickets in read-only history.
- Source pending badges and reviewed/total indicators exclusively from Product knowledge suggestions. Keep review optional.

## Lessons

Add `/knowledge/lessons` with a category filter, selectable summaries and a detail editor. Use the shared normalized catalog for both editors, filtering and ticket category choices, including empty explicit categories and lesson-only categories.

Show available originating ticket, implementation exchange and source revision as read-only provenance. Resolve ticket links through the existing board ticket lookup, including archived tickets. Show unavailable origins as plain text.

Allow direct edits to summary, body and categories. Confirm deletion of the selected lesson. Use session form tokens and redirect after successful writes, retaining the filter where applicable. Preserve provenance and keep lesson mutations independent of Product knowledge reviews.

## Compatibility and feedback

Redirect legacy GET routes `/memories`, `/memories/new`, `/memories/proposals` and `/memories/history` to corresponding Knowledge views. Resolve `?memory=` through the board’s migration mapping. Show an explicit missing-entry state for unresolved targets. Retain the `#memory-proposals` ticket anchor for bookmarks.

Update board and ticket fragments, investigation category labels, validation messages, notices, `TicketIntegrity` descriptions and the Problems heading. Use **entry** for singular Product knowledge. Preserve diagnostic identifiers.

Provide distinct empty, no-match, unavailable and validation states. Associate errors with fields, announce alerts and save confirmations, and retain keyboard-accessible navigation.

## Verification

- Extend `MemoryControllerTest` and UI demo fixtures for entry creation, editing, review modes, category changes, rejection, stale drafts and archived history.
- Exercise lesson filtering, provenance, editing, confirmed deletion and missing origins. Assert unchanged Product knowledge counts and history with mixed fixtures.
- Verify legacy redirects after entry renaming, unresolved targets, Problems terminology and board isolation.
- Check desktop and narrow layouts, keyboard navigation, accessible feedback and consistent Back to board placement.
- Run `mvnw.cmd test` and `mvnw.cmd checkstyle:check` during implementation. The pinned checkout has MockMvc coverage and no `PagesIT`.

Design only. No files changed or tests run.