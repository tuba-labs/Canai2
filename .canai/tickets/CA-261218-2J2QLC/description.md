## Objective

Make investigation chat feel like ChatGPT by displaying the assistant's answer progressively as Codex generates it. Retain separate progress messages while Codex inspects the repository.

## Current behaviour

The investigation window already maintains a Server-Sent Events (SSE) connection. InvestigationStream publishes conversation snapshots and progress messages, but the answer appears only after InvestigationRunner receives and validates the complete response.

The current Codex integration uses `codex exec --json`, which delivers completed agent messages. Codex App Server supports incremental answer text through `item/agentMessage/delta`. Canai already uses its stdio protocol for quota queries.

## Implementation

### Codex integration

- Introduce streaming support through the existing harness abstraction, keeping provider-specific protocol handling inside the Codex integration.
- Use Codex App Server over stdio for ordinary investigation chat, including new conversations and resumed threads.
- Preserve read-only execution, configured model and effort, explicit thread identity, concurrency limits, cancellation, timeouts, usage reporting and run logging.
- Keep progress messages separate from answer content. Never forward raw provider events, command output, internal reasoning or authentication data to the browser.

### Response handling

- Retain the `investigation-v1` JSON response contract. Incrementally decode the `answer` field so the user sees readable Markdown throughout generation. Handle JSON escapes and character sequences split across chunks.
- Treat streamed content as a provisional preview. Continue recording and validating the complete response through the existing exchange lifecycle.
- Keep the growing answer in memory for the active attempt. Extend the existing SSE connection to deliver updates and restore the current preview when a browser reconnects.
- Ensure slow clients and reconnects cannot lose or duplicate answer content. Associate updates with the active attempt so cancelled or retried runs cannot overwrite a newer response.

### Investigation window

- Display one growing assistant message with a subtle typing cursor.
- Render Markdown progressively, including code blocks, without rebuilding the entire conversation for each update.
- Follow the growing answer while the user is near the bottom. Pause automatic scrolling when the user scrolls up and provide a jump-to-bottom control.
- Keep progress messages visible separately while Codex works.
- On successful completion, replace the preview with the existing validated rendering, preserving repository links, attachments, Mermaid diagrams, copy controls and usage metrics.
- Preserve Stop and Retry. Interrupted or invalid previews must never become completed answers or affect unseen-answer tracking.

## Scope and exclusions

Limit streaming to ordinary investigation chat. Keep ticket suggestion generation, ticket breakdowns and automated ticket workflows on their existing execution paths. Preserve conversation continuity when creating ticket suggestions from a streamed conversation.

Reuse the existing SSE infrastructure, frontend technology and persistence format. No WebSocket infrastructure, frontend framework replacement or storage migration is required. Do not persist individual answer chunks or simulate streaming by animating an already completed response.

## Compatibility and verification

Confirm the installed Codex version supports the required App Server notifications, thread resumption, cancellation and interoperability with the existing ticket suggestion path. Establish predictable behaviour when streaming is unavailable, without accidentally submitting the same request twice.

Use deterministic fixtures and test doubles for automated protocol, lifecycle and HTTP tests. Include browser-level verification of the live rendering and scrolling behaviour.