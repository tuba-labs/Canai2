## Integration dependencies

Pinned source `8d5ff10` still uses filename-based memories. Integrate after CA-261218-7E4A8B provides managed MCP connections. Reuse its prerequisites for stable Product knowledge IDs (CSZMUS), Lessons and shared categories (CX74H6), published board revisions (H2YSXB) and revision-aware MCP reads (B36BPE). Leave implementation reply contract changes to CA-261218-EHAB3W.

## Prompt context

- Preserve `${ticket}` and existing direct ticket data in `${fullTicket}`, including active goals, attachments, comments, design and ordered interview answers. Retain separate test results and operation context on resume.
- Replace `PromptMemories` with a resolver using one immutable board knowledge snapshot per invocation. Within the existing consistent ticket read, collect selected categories and direct associations. Match approved Product knowledge by either route and published Lessons by category only. Use shared category normalization, deduplicate by kind and stable ID, then sort each collection by ID. Leave unresolved associations visible in Problems.
- Expose `productKnowledge.facts` as complete text strings, `productKnowledge.references` and `lessons.references` as objects containing only `id` and `summary`. Reuse the catalog's fewer-than-200-Unicode-code-points classification. Never inline Lesson bodies. Emit empty arrays for empty selections.

## Templates and compatibility

Extend `PromptVariables`, `PromptContextValues`, `TicketPromptSections` and `PromptYaml` with `${productKnowledge}`, `${lessons}`, their collection selectors and equivalent `${fullTicket.*}` selections. Include each canonical section once in `${fullTicket}`. Keep `${memories}` and existing nested selectors as compatibility aliases for Product knowledge with path-free references.

Update bundled design, implementation and resume instructions to explain approved knowledge, advisory Lessons and ID-based MCP retrieval. Reserve `operation.boardCheckout` path resolution for attachments. Update `placeholder-help.yml` descriptions and examples through the existing settings help interface. Preserve independent app and board override reviews, baselines and keep/edit/inherit choices through `PromptTemplates`.

## Revision and execution

Have `BoardPromptManager` supply revision-aware catalog access. `BoardPromptService` returns the snapshot's full Git object ID alongside text and contract in `RenderedPrompt`. Persist it through existing `contextRevision` fields in workflow start, cancellation claim and both rewrite paths. Keep rendering and previews free of history writes.

Bind managed MCP reads to the saved request's board and revision through `TicketHarnessRunner`. Report unavailable required knowledge explicitly without falling back to newer content. Fresh attempts may capture newer knowledge while retaining the source checkout. Recovery of saved replies preserves the original exchange and contract. Legacy requests without revisions remain readable.

## Verification

- Extend prompt context tests with 199/200-code-point bodies containing supplementary characters, short Lessons, overlapping links, normalized categories, unrelated and unpublished entries, deterministic ordering and absence of storage paths.
- Verify bundled prompts retain ticket context and resume feedback. Exercise every new selector, help example and legacy alias. Test independent override upgrades and unchanged ticket history, activity and version after previews.
- Use fixture harness and MCP tests to capture revision A, change knowledge to B, retrieve A's original content, then resume against B with unchanged source checkout. Cover unavailable revisions and saved-reply recovery.
- Run `mvnw.cmd test`, `mvnw.cmd checkstyle:check` and targeted `TicketFilesystemIT#gitCheckoutPreservesUploadBytesAndExactPromptLineEndings` during implementation.

Design only. No code changes or tests run.