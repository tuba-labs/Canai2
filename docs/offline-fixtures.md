# Offline workflow tests

Construct fresh fixtures for each test. Inject their adapters into the production workflow.
Use Mockito `verify` on the Git and storage adapters to inspect arguments, including rejected
calls. Unsupported operations raise an assertion naming the method. Use `doReturn` or
`doAnswer` to script extra calls on a strict double.

## Source and board history

`OfflineTestingSessionTest` runs a production testing session in memory. Start a history with
`git.commit()`, pass parent IDs to subsequent commits and set a remote head with
`git.branch("test", base)`. Inject `git.merges`, `git.branches` and `git.workspace` from the
same `OfflineGit`. Move the branch between refresh and publish to invalidate a review.
Use `missing` for a known absent branch or `offline(true)` for a network failure.

- Mark workspace edits with `edit(checkout)`. After `conflictOnRework()`, mark the resolution
  with `edit(merge)` before publishing the ticket.
- `nextPush(REJECT)` leaves the branch alone. `nextPush(LOSE_ACK)` advances it before
  failing. Check `pushes()` separately from publication attempts.
- For board data inject `OfflineBoardHistory.history`. `localChange()` and `remoteChange()`
  advance independent tips. Use `loseNextAcknowledgement()` to interrupt confirmation.
- The graph models ancestry, not trees or file contents. Keep CLI verification in manual
  integration. `GitMergeIT#changedTestingTipMatchesOfflineContract` and `OfflineGitTest`
  run the same publication contract.

## Tickets

`new MemoryTickets(clock, defaults).store` supports ordinary ticket drafts, unanswered
goals, origins, merge records, prerequisite lists and promotion batches. Use empty lists for
uploads, categories and prompt attempts. The fixture uses production ticket allocation and
ticket locks. Use `readSnapshot` to compose reads and `readConsistently` for owned writes.

Call `failNext(Failure.AFTER_REGISTRATION)` before a promotion. The ticket and children
remain visible. Retry through the workflow so it can find the origin and finish the batch.
See `InvestigationPromotionTest` for a temporary investigation with in-memory tickets and
`MemoryTicketsTest` for the shared file contract. Use `TicketRepositoryFixture` for journal
recovery, serialization, validation of complex drafts and response history.

## Time, replies and reconnects

- Advance a `ManualClock` explicitly. Queue work on `ManualExecutor` and call `runNext()`,
  or `take()` two tasks to run them in reverse order. Clock changes never drain the queue.
- Call `ControlledHarness.expectRun()` per launch. Its handle can reply or fail before or
  after cancellation. Inspect `calls()` and `cancellationRequested()` independently.
- In delivery tests pass the executor to `ManualDispatch`. Set `RecordingProvider.scripted`
  to true and queue `results` for sends and `reconciliations` for status checks.
- In a Node test install `BrowserTransport` with `install(t)` before importing the page.
  Queue fetches in order, then drive one timeout at a time with `nextTimer()`. Use
  `defer` to control reply order or `loseAcknowledgement` to interrupt the response body
  after acceptance. Teardown checks for missing and unexpected fetches. Keep tests that
  install global mocks sequential in their process. The counts cover application fetches
  and simulated acceptances. Use a browser with loopback HTTP for transport retries.
