## Approach

Design against `test` at `8d5ff10`. Extend the existing harness and SSE connection. Keep `investigation-v1`, exchange storage and completed-answer rendering unchanged.

### Codex execution

- Add an optional response-text listener to `HarnessRequest`, preserving existing constructors. `InvestigationRunner` supplies it only for `Kind.CHAT`. Keep `SINGLE`, `BREAKDOWN` and automated workflows on their existing execution paths.
- Implement a streaming `HarnessRun` inside the Codex integration. Reuse `CodexCli`, executable selection, environment filtering and run directories. Launch one stdio App Server per attempt through `HarnessRunManager`.
- Follow the [App Server protocol](https://learn.chatgpt.com/docs/app-server). Initialize, start a persistent thread or resume the exact saved thread UUID, then submit one `turn/start`. Apply the checkout, read-only sandbox, disabled approvals, configured model and effort. Preserve abbreviated follow-up prompts.
- Correlate requests, thread, turn and message IDs. Forward eligible agent-message text deltas only. Route completed progress objects through existing `CodexProgress` validation. Ignore reasoning, tools, historical items and unrelated messages. Keep diagnostics and credentials outside browser events.
- Use the completed agent message as the authoritative response after successful `turn/completed`. Capture per-turn usage, accounting for cumulative counters and resumed sessions. Retain prompt, diagnostic and final-response logging without recording individual answer deltas.
- Stop and timeout request `turn/interrupt`, then terminate the process tree after bounded cleanup if necessary. Release scheduling capacity only after actual shutdown.

### Preview and completion

Introduce an attempt-scoped incremental JSON decoder in `app.investigation`. Recognize the top-level `answer` string and emit decoded Markdown prefixes. Carry escape, Unicode hex and surrogate-pair state across chunks. Reject malformed or ambiguous prefixes. Never expose the surrounding JSON or concatenate independent agent messages.

`InvestigationRoom` owns the current exchange UUID, growing answer and monotonic preview revision. Synchronize updates with lifecycle transitions. Ignore callbacks from superseded or stopping attempts. Clear the preview on Stop, failure, timeout, completion and Retry.

Preserve `prepare → record → validateReply → finish`, including thread identity checks. Only validated completed chat exchanges advance `Conversation.lastAnswer()`, board answer IDs and unseen tracking. Retry retains the user turn and creates a fresh exchange.

### SSE and investigation window

- Extend room signals and conversation snapshots with attempt identity, preview revision and current preview. Capture consistent state under the room lock. Send outside it.
- Add a `preview` SSE event carrying the complete current prefix rendered through the existing escaped, URL-filtered `MarkdownRenderer`. Coalesce rapid changes at approximately 50–100 ms intervals. Slow subscribers receive the latest prefix without accumulating queues. Every reconnect receives the current conversation and preview. Preserve separate progress events and keepalives.
- Update `investigation.js`, `investigation.html` and `app.css`. Maintain one provisional assistant article with a subtle cursor. Replace only its content on newer matching revisions. Keep earlier DOM nodes intact, progress in `#typing` and incomplete Mermaid diagrams as fenced code.
- Preserve the existing 65 px near-bottom threshold. Pause following when the user scrolls away. Provide a keyboard-accessible jump-to-bottom button. Follow content resizing only while pinned.
- Terminal conversation snapshots remove the preview and restore normal rendering, including `ChatLinks`, attachments, Mermaid, copy controls and metrics. Never assign `data-answer` to previews.

## Compatibility and integration

Installed Codex `0.178.0` and `0.177.1` expose stdio App Server, the required notification and interruption identifiers, and `exec fork`. Runtime interoperability remains to be verified with an isolated fixture provider.

Use existing `exec` once when streaming is demonstrably unavailable before submission. If an accepted turn supplies no deltas, display its validated final response normally. After submission or uncertain delivery, never automatically resubmit. Report failure and offer Retry.

CA-261218-39X6KG already supplies read-only scheduling. Coordinate `HarnessRequest`, `InvestigationRunner` and Codex launch changes with CA-261218-7E4A8B for managed MCP configuration. Preserve source checkout selection under CA-261218-NNRK65. Coordinate shared rendering and visibility changes with CA-261218-7NJSCC, CA-261218-3D34MZ and CA-261218-A7R6X5. No blocking prerequisite identified.

## Verification

- Extend `FixtureCodex` and harness tests with deterministic stdio exchanges covering initial and resumed turns, interleaved notifications, usage, cancellation, timeout, unsupported capability and exactly-once submission.
- Test every split position across escaped JSON, Unicode and Markdown. Cover malformed replies, rapid updates, stale callbacks and authoritative final text differing from the preview.
- Extend `InvestigationControllerTest` with concurrent SSE subscribers, reconnects, slow consumption, Stop, Retry, unchanged storage and unseen counts. Verify both suggestion modes fork the streamed thread and subsequent chat resumes the original.
- Exercise `UiDemoApplication` with a gated streaming `UiDemoHarness` in a browser. Verify visible growth before completion, stable earlier messages, scrolling, refresh, multiple windows, final controls and interruption recovery.
- Run `mvnw.cmd test` and `mvnw.cmd checkstyle:check`. Keep automated checks offline and token-free.

Design only. No source changes or test execution.