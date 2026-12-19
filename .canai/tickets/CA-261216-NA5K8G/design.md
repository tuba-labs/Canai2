## Scope

At `53139d2`, AI Rewrite is the only user-initiated synchronous Codex operation. Cover both new drafts and saved To do tickets. Keep queued workflow execution and automatic quota polling unchanged.

## Progress and delivery

- Add synchronous progress instructions through `PromptCatalog`, including for overridden templates. Request an early, meaningful update and subsequent changes using `{"progress":35,"message":"Checking existing goals"}`. Allow a null estimate when unknown. Keep `rewrite-v2` unchanged. A final reply field would arrive too late.
- Reuse `CodexProgress` parsing with complete `item.completed` agent messages captured by `CodexOutput`. Accept bounded, strictly validated updates. Preserve existing numeric estimates, command timing and raw logs. Ignore malformed events, tool output and ordinary prose.
- Pass an optional per-invocation progress listener through `TicketHarnessRunner` and `BoardTicketRewriter`. Keep synchronous updates out of board-wide `TicketProgress`, ticket history and activity.
- Support `application/x-ndjson` on both rewrite POST routes. Flush progress events as received, followed by exactly one validated result or sanitized error. Isolate delivery from stdout capture using a bounded queue. Preserve existing JSON responses for ordinary callers, authorization, optimistic locking, timeout handling and exchange recording. Continue reading the final reply exclusively from `--output-last-message`.

## Editor

Add a compact, labelled native progress bar to the existing review dialog in `register.html`. Use a reusable JavaScript stream reader from `ticket-rewrite.js`. Start indeterminate immediately, display valid estimates from 0–99 and announce each message through the existing status region using `textContent`.

On success, hide progress and populate the existing review from `PromptReply.Rewrite`. Preserve **Apply selected**. On failure, timeout or truncated stream, clear progress, restore controls and show the error without changing draft fields. Ignore late events after dismissal or replacement.

## Integration and verification

No blocking ticket dependencies. Preserve editor changes from `CA-261216-AYDVDJ`, `CA-261216-LDQBWX` and `CA-261216-BWU5JK`. Keep board polling from `CA-261216-TNPJLG` independent.

Extend prompt, Codex fixture and rewrite controller tests. Hold completion until an intermediate message is observed, then verify the validated result and stored exchange exclude updates. Cover malformed events, concurrent attempts, missing estimates, invalid replies, failures and disconnects. Browser-check both editor paths with a delayed demo harness, including dismissal and retry. Run `mvnw.cmd test` and `mvnw.cmd checkstyle:check`.

Tests unrun. Design only.