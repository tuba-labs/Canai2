## Approach

Design against `test` at `18bb3df09ad2374b6fb870d682665ecc6e2d4c6a`. Preserve the existing `WorkDrain.drain()` JMX operation, launcher and deployment scripts.

### Restart coordination

Introduce an application-wide `RestartAdmission` service shared by `WorkDrain`, ticket scheduling and interactive operations. Protect phase transitions, admission and counters with one monitor. Return close-once permits for accepted work. Publish immutable status snapshots under the same monitor. Perform execution, persistence and blocking waits outside it.

| Phase | New workers | Interactive AI | Ordinary writes |
|---|---|---|---|
| Normal | Allowed | Allowed | Allowed |
| Pending · tickets | Suspended | Allowed | Allowed |
| Pending · AI | Suspended | Rejected | Allowed |
| Restarting | Suspended | Rejected | Rejected |

- On drain, close worker admission immediately. Reserve each worker before lease acquisition in `TicketWorkers`. Release failed reservations and count submitted tasks through actual workflow completion and lease release, including cancellation before execution. Retain orderly executor shutdown and heartbeat polling in `BoardTicketEngine`.
- Advance phases atomically when the last relevant permit closes. Skip empty phases, including when the optional engine is absent. Repeated drain calls observe the same transition.
- Keep `DrainingRequests` responsible for mutation admission until request completion. Preserve GET, HEAD and OPTIONS access. During Restarting, return HTTP 503 with a readable restart message. Wait for admitted writes, executor termination and outstanding harness cancellations before returning to `StopCanai`.
- Share cancellation tracking between `TicketHarnessRunner` and `RateSuggestionService`. Register cancellation before requesting it and retain it until harness completion. Preserve investigation cancellation handling and existing harness capacity limits.

### Interactive operations

Acquire AI admission before creating exchanges, saving uploads or starting background work. Reject closed admission with HTTP 503 before committing streaming responses.

- `InvestigationRoom.send` covers chat, retry, single-ticket suggestions and breakdowns. Transfer the permit to the virtual thread through response recording, validation and `finish`. Release on preparation or launch failure. An HTTP 202 leaves the operation tracked.
- `TicketRewriteController` and `ModelPricingController` hold permits across synchronous and streamed execution. Preserve `OperationStream` completion joining after client disconnects. Count accepted operations waiting for harness capacity.
- Keep registration, editing, approvals, interview answers, investigation management, proposal promotion and manual pricing saves available throughout Pending. Existing transactions persist eligible work for the restarted scheduler.

### Shared navigation and recovery

Apply the ui-design skill in `layout.html`, `BoardNavigation` and `app.css`. Add one compact, accessible status region beneath the navigation, aligned with the shared gutter. Preserve settings alignment, board back links and investigation viewport space.

- During Pending, show live worker counts and explain deferred scheduling. During the AI wait, show remaining operations by kind and explain the cutoff. Use a prominent restarting notice once mutations close, with automatic reconnection wording and no duration estimate.
- Render initial state server-side. A shared JavaScript module polls a lightweight, uncached GET endpoint returning phase, counts and application instance ID. Refresh on page visibility changes and reconnect with bounded backoff. Handle short restarts missed between polls.
- Gate relevant buttons, keyboard actions, native submissions and fetch calls. Preserve existing validation and disabled states. Keep editor DOM, selections, attachments and investigation drafts intact during interruption. Handle restart rejection or uncertain delivery without navigating away or automatically replaying mutations.
- On instance change, obtain a fresh session `FormToken` before enabling submissions. Update all token fields and investigation request headers. Preserve optimistic versions and revisions. Resume board polling and investigation SSE without replacing dirty editors or proposal selections.
- Preserve session-owned `TicketRewriteDrafts` and `ReleaseCandidateDraft` state across graceful restart with a short-lived, browser-bound handoff under `CanaiRuntimeDirectory`. Use typed records and separate rewrite attempts. Retain candidate IDs, registration receipts and branch checks without persisting session credentials or publishing unregistered tickets.

## Integration dependencies

No blocking prerequisite identified. Coordinate investigation lifecycle and reconnect changes with CA-261218-2J2QLC, harness completion tracking with CA-261218-7E4A8B, and approval forms with CA-261218-B6LC2G. Keep scheduling counts independent of board presentation in CA-261218-ZLRSLT. Preserve repository service boundaries for CA-261218-EZYU3R and CA-261218-H2YSXB.

## Verification

- Extend `BoardTicketEngineTest` with gated workers across boards, continuing heartbeats, saved results, successful pending writes and deferred execution after restart. Cover idle and disabled-engine configurations.
- Use latches, controlled futures and fixture harnesses to race both cutoffs. Verify exactly-once admission and completion, investigation persistence after HTTP 202, disconnected streams, failed launches, cancellation completion and repeated rejected attempts.
- Add MockMvc coverage for permitted and rejected operations in each phase, read availability, accurate status and fresh-session submissions. Exercise `UiDemoApplication` in multiple browser tabs through restart, including unsaved text, uploads, proposal edits, draft history and duplicate prevention.
- Run `.\mvnw.cmd test`, `.\mvnw.cmd checkstyle:check` and `.\mvnw.cmd -Pmanual-integration '-Dtest=PowerShellDeploymentIT#waitsForWorkAndDeploysTheRevisionPublishedDuringDrain' test`. Preserve the held-write, overlapping deployment and latest-revision assertions.

Design only. No source changes or test execution.