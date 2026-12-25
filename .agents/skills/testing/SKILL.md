---
name: testing
description: Use when writing, reviewing or speeding up Canai tests, choosing shared fakes or checking whether duplicate coverage can be removed.
---

# Choose the smallest test that can catch the bug

Name the defect and the observation that would expose it. For example, a lost reply
may leave a ticket registered twice. Count durable IDs and receipts after retry.
A successful return alone would miss the second ticket.

Follow [AGENTS.md](../../../AGENTS.md#verification) for which checks to run.
These examples use Java 21, Spring Boot 3.5, Maven Surefire and Node's test runner.

## Choose the boundary

- For a decision over values, construct the production class directly in a JUnit
  Jupiter test. Use fixed inputs, explicit time zones and AssertJ assertions on
  the result, state and forbidden side effects. Parameterize inputs that exercise
  the same contract. Adapted from [Awesome Copilot java-junit](https://github.com/github/awesome-copilot/blob/main/skills/java-junit/SKILL.md).
- For state across calls, give each test fresh [offline fixtures](../../../docs/offline-fixtures.md).
  Inject their adapters into the real workflow. Keep automated suites offline and
  token-free. Simulate remotes, agents and HTTP, and let unexpected calls fail.
  This adapts [GitHub Desktop testing](https://github.com/desktop/desktop/blob/development/.github/skills/testing/SKILL.md)
  to Canai's separate source and board histories.
- For request binding, session tokens, validation and redirects, focus MockMvc on
  one route. In `TicketRegistrationControllerTest`, select
  `quickRegistrationUsesOnlyTypeTitleAndBoardDefaults`. Compare a missing token
  (403), invalid title (400) and valid post (redirect and stored defaults).
  This fixture already loads the application. Reserve full Spring setup for
  wiring, rendering or interactions that need it. For conditional listeners,
  enable the engine in the fixture and observe queued work before running it.
  Adapted from [Awesome Copilot spring-boot-testing](https://github.com/github/awesome-copilot/blob/main/skills/spring-boot-testing/SKILL.md).
- Keep lightweight scale checks deterministic. For example, generate a page plus one
  record in memory and check order, the boundary ID and the next page for gaps
  or duplicates. Select the disk-scale probe only for actual file or cache costs.

## Drive production decisions

The Java fragments use the named test classes' fields, helpers and imports.
Use the matching package for package-private collaborators.

**Source publication.** In `OfflineTestingSessionTest`, `session()` wires a
`TestingSession` to one `OfflineGit`. Move the remote after review.

```java
final TestingSession session = session();
final String branch = TicketBranchName.forTicket(session.current().metadata());
git.branch("test", base);
git.edit(git.workspace.open(board, workspace, branch, base, true));
assertThat(session.refresh()).startsWith("READY ");
final String first = session.plan().checkpoint().source();
git.branch("test", git.commit(base));
assertThat(session.publish(first, base, List.of(), List.of())).startsWith("ADVANCED ");
assertThat(git.pushes()).isZero();
```

For a lost reply use `git.nextPush(OfflineGit.Push.LOSE_ACK)` before a valid
publish. Expect unconfirmed publication, then `session.refresh()` to confirm
the verified commit with exactly one push. For real checkout contents, Git CLI
ancestry and divergent writers, select an opt-in Git history test below.

**Board synchronization.** Reuse the temporary registration, managers and
`data` from `BoardSynchronizationTest.publishesBothIndexesAfterIncomingAdvance`.
In a new test, use this block after that setup, omitting the mocked history
and sync. Set consent only in the temporary fixture.

```java
Files.writeString(data.resolveSibling("share-board-history.txt"), board.gitPath());
final OfflineBoardHistory remote = new OfflineBoardHistory();
final BoardSynchronization sync = new BoardSynchronization(boards, tickets, knowledge,
    remote.history, new RestartAdmission());
remote.localChange();
remote.loseNextAcknowledgement();
sync.synchronize(board);
assertThat(sync.problem(board)).isPresent();
sync.synchronize(board);
assertThat(sync.problem(board)).isEmpty();
```

Add the import for `org.tubalabs.canai.integration.git.OfflineBoardHistory`.
For divergence, call both `remote.localChange()` and `remote.remoteChange()`
from the same synchronized state and expect the problem to persist.

**Versions and batch receipts.** Use the same contract against both stores as
in `MemoryTicketsTest`. In its `check` helper after `repository.batches().publish(batch)`,
use this short contract to check a child write and a stale edit.

```java
assertThat(repository.batches().complete(batch)).isTrue();
repository.goals().add(id, 1, "tester", "Second");
assertThat(repository.metadata(id).version()).isOne();
final TicketDbo newer = repository.tickets().saveTicket(initial.toBuilder()
    .title("Updated").build());
assertThat(newer.version()).isEqualTo(2);
assertThatThrownBy(() -> repository.tickets().saveTicket(initial))
    .isInstanceOf(TicketOptimisticLockingException.class);
assertThat(repository.tickets().find(id)).contains(newer);
```

For a production retry, follow the tagged recovery case in `InvestigationPromotionTest`.
Construct `new MemoryTickets(CLOCK, DEFAULTS)` as `memory` and pass `memory.store`
to `new InvestigationPromotion(chat, memory.store)`. With one Ready selection in
`edits`, call `memory.failNext(Failure.AFTER_REGISTRATION)` before
`promotion.create(conversation(List.of(), List.of()), turn, edits, "reviewer")`.
Expect `TicketStorageException`. Capture the single ID in `memory.store.history().allIds()`.
Check `memory.store.batches().pending(id)` is present, readiness is false and
`chat.receipts.list(message)` is empty. Retry with
`promotion.create(conversation(List.of(), edits), turn, edits, "reviewer")`.
Expect only the original ID, no pending batch, Ready and one receipt for that ID.
To isolate the batch write itself, repeat with `Failure.BEFORE_BATCH_RECEIPT`
and `Failure.AFTER_BATCH_RECEIPT`. Check `memory.store.batches().pending(id)`
before retry. Only the first failure leaves the batch pending. Both have saved
the investigation receipt, so rebuild the retry input with
`conversation(chat.receipts.list(message), edits)`.

**Time and completion.** In `ControlledHarnessTest`, separate cancellation from
actual exit. Advancing time does not execute queued work. Use events or futures
to establish ordering and avoid sleeps.

```java
final ManualClock clock = new ManualClock(Instant.EPOCH);
final HarnessActivity activity = new HarnessActivity(clock);
final ControlledHarness agent = new ControlledHarness(engine);
final ControlledHarness.Run late = agent.expectRun();
final HarnessRun started = agent.start(request);
activity.observe(started);
final ManualExecutor replies = new ManualExecutor();
replies.execute(() -> late.reply("Late reply"));
clock.advance(Duration.ofHours(1));
started.cancel();
assertThat(late.cancellationRequested()).isTrue();
assertThat(activity.running()).isOne();
replies.runNext();
assertThat(activity.running()).isZero();
```

Use `take()` twice to run the second task before the first. To test a failed
agent completion, plan a separate run and call `fail(new AgentException("Offline"))`
on its handle.

**HTTP failures.** In `SlackProviderTest`, `SlackFixture` binds a mock HTTP
server to the real provider. Script two independent outcomes and verify requests
with `slack.verify()` in teardown. A timeout leaves delivery uncertain.

```java
slack.post().andRespond(withException(new ConnectException("offline")));
slack.post().andRespond(withException(new SocketTimeoutException("lost")));
assertThat(sendReply()).isEqualTo(Result.failure(Status.RETRY));
assertThat(sendReply()).isEqualTo(Result.failure(Status.UNKNOWN));
assertThat(provider.idempotent()).isFalse();
```

## When reopening matters

Memory covers retry decisions. It cannot prove byte preservation, journal
discovery or cache reconstruction. For a small round trip in
`TicketRepositoryFixture`, save `final TicketDbo ticket = create();` and call
`open()` on the same `@TempDir`.
Compare `store.tickets().find(ticket.id())` with the saved ticket including the
mixed line endings. A read from the original store could hit its cache.

Use `TicketIntegrityTest` to work through an interrupted update.

1. Create two tickets. Under the first ticket's `.canai/.ticket-work/{id}`,
   copy the original description to `old/description.md`, write a different
   `new/description.md` and write `plan.yml` with `operation: update`. Leave
   the live file untouched and the journal uncommitted.
2. Call `open()`. Expect only the other ticket in `store.tickets().listActive()`,
   an Unfinished problem, and `TicketDataException` on a comment write to the
   affected ticket. Read both generations and verify their exact contents.
   This proves isolation. Reopening alone must never choose a winner.
3. Simulate reviewed rollback **in the temporary fixture only**. Check that the
   live description still equals the original, move the whole journal aside with
   `Files.move(work, checkout.resolve("reviewed-write"))` and call `open()`
   again. Assert the original ticket, version and activity time, both IDs in the
   active list and no remaining problem. Verify the proposed bytes still exist
   in the preserved journal.
4. For a partially published archive, use
   `TicketFilesystemIT#retainsBothGenerationsWhenAFileLockInterruptsAnArchiveCommit`
   on Windows. It forces a real lock failure, reopens and checks the activity
   files, restores description and metadata from backups, moves the journal
   aside and refreshes. Simply removing the journal would expose mixed files.

## Reconnect without a second submission

Use observable page state and network evidence, adapting
[Anthropic webapp-testing](https://github.com/anthropics/skills/blob/main/skills/webapp-testing/SKILL.md)
to Node and the repository's headless browser fixtures.

1. In `src/test/js/browser-transport.test.mjs`, install `new BrowserTransport()`
   with `transport.install(t)` before importing `restart.js`. Queue
   `transport.expect("GET", "/session", normal)` and
   `transport.loseAcknowledgement("/submit")`. Call production
   `mutate("/submit", { method: "POST", localProgress: true })` once.
   Await the response and assert that reading its body rejects.
2. Queue `transport.disconnect("/status")` twice and await
   `transport.nextTimer()` twice. Expect OFFLINE. Queue a normal status GET
   and advance one timer. Assert NORMAL, one `canai-connected` event, exactly
   one POST in `transport.calls` and one entry in `transport.accepted` after
   reconnect. Leave teardown verification enabled to catch extra fetches.
3. For actual transport behavior, adapt the loopback server and isolated profile
   in `restart-forms.test.mjs`. Click Save once. Accept the write, flush headers,
   then interrupt the body. Fail status reads until the offline notice appears.
   Restore reads and wait for the notice to clear and current state to render.
   Verify one saved change, preserved unsent edits and no automatic resubmission.
   Count application fetches, server POSTs and accepted writes separately.
   Expect one of each for this body interruption. A disconnect before headers can
   trigger a browser retry of one fetch. Check that the revision guard still
   permits only one write. Also check success with a real bodyless 204.

## Select a check

Run from the repository root. Substitute `.\mvnw.cmd` for `./mvnw` on Windows.
Confirm the intended cases ran, especially for method-level tags and browser skips.

| Scope | Command |
| --- | --- |
| Focused unit or file contract | `./mvnw '-Dtest=MemoryTicketsTest' test` |
| Unit suite | `./mvnw test` |
| Spring or multi-service `*Test` with `@Tag("automated-integration")` | `./mvnw -Pautomated-integration '-Dtest=OfflineTestingSessionTest' test` |
| One controller scenario | `./mvnw -Pautomated-integration '-Dtest=TicketRegistrationControllerTest#quickRegistrationUsesOnlyTypeTitleAndBoardDefaults' test` |
| Automated integration suite | `./mvnw -Pautomated-integration test` |
| Opt-in `*IT` with `@Tag("manual-integration")` | `./mvnw -Pmanual-integration '-Dtest=GitBoardHistoryIT#syncsBoardOnlyAndRejectsDivergentWriters' test` |
| Explicit disk-scale run (hundreds of thousands of temporary files) | `./mvnw -Pmanual-integration '-Dtest=TicketCacheScaleIT#measure' test` |
| JavaScript recovery | `node --test src/test/js/browser-transport.test.mjs` |
| Loopback browser forms (set `CHROME_BIN` if discovery fails) | `node --test src/test/js/restart-forms.test.mjs` |
| Unit, automated integration and Checkstyle | `./mvnw verify` |

Check affected views, states and interactions in a browser for CSS or JavaScript
alone and skip Maven tests. A Node simulation cannot establish browser behavior.

## Before removing a duplicate

Inventory each case by initial state, action, failure point, boundary and observable
assertions, including negative checks. Map each row to a surviving method and its
suite. Move unique assertions or inputs first. A stale save in memory and a stale
save after reopening may protect different contracts.

Run both versions on the same inputs. Where feasible, reproduce the original defect
or temporarily reverse the relevant decision in isolation. Confirm the survivor
fails for the same reason and passes with the fix. For example, allow a stale save
and check that the survivor fails on the missing rejection. Separately simulate
a write that throws after overwriting the title to exercise the state assertion.
Keep distinct boundaries or uncertain cases. Remove only proven overlap,
rerun the affected suite and record the mapping and results.

## Avoid waiting for the clock

- Exercise elapsed-time rules with a manual clock, monotonic time supplier or
  controlled scheduler. In `GitTransferTest`, a fake process advances time by
  the requested wait. The real output parser resets the idle timer. Keep a
  separate short process check for piping stderr and stopping descendants.
- For a real process or browser, release a held operation when the relevant
  state is observable. Use a deadline only to diagnose a stuck operation.
  If the external timeout itself is the contract, shorten it in the fixture
  when possible. Gate unavoidable long waits behind an explicit extreme run
  and document the changes that warrant it. See
  [Windows launcher checks](../../../docs/windows-deployment.md#windows-measurement).
- For temporary browser checks, start one disposable application per compatible
  set of checks. Reuse it across viewports and assertions. Reset test data or
  use separate browser contexts for isolation. Restart when verifying recovery
  or persistence. Report startup and interaction timings separately when the
  runner measures them separately.

## Review time without gating

Follow [shared/test-timings.md](../../../src/main/resources/prompts/shared/test-timings.md)
when `report_test_timings` is available. Use only runs already required.

- Immediately before each command send `action="begin", run=1`. Increment the run
  for each fresh invocation. Reuse it for delivery retries.
- After Maven, even on failure, send `action="surefire"` with the same run to
  import fresh `target/surefire-reports/TEST-*.xml`. Never transcribe those cases.
- For other runners send `action="cases"` on that run, up to 100 per batch.
  For multiple batches number from 1 with `more=true` until the last. Use stable
  qualified suite and method IDs without arguments, paths, display text or output.
  Include fast passes, measured zero and timed failures. Omit skipped, reused
  and untimed cases. Never derive case times from totals.
- Review individual cases and cumulative cost by class and suite. Flag automated
  cases around five seconds or longer and unit suite execution above roughly ten
  seconds for investigation. Many short cases can repeat expensive setup.
  Compare like runs and distinguish suite elapsed time from summed parallel work.
  These are advisory signals. Add no timeout or performance gate. Elapsed time,
  missing timings and reporting errors never decide verification or publication.
