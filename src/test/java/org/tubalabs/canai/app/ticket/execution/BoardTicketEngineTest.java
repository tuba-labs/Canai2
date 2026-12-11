package org.tubalabs.canai.app.ticket.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.register;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.registrations;
import static org.tubalabs.canai.app.settings.BoardSettingsFixture.createHookSettings;
import static org.tubalabs.canai.app.settings.BoardSettingsFixture.createSettings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.prompts.AppPromptService;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Tier;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.PromptDefinition;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;
import org.tubalabs.canai.tools.IdGenerator;

class BoardTicketEngineTest {
  private static final EngineChoice ENGINE = new EngineChoice("fixture", null, null);
  private static final String QUESTION = """
      {"outcome":"needs_input","questions":["Which region?"],"progress":"Found the settings."}
      """;
  private static final String DESIGN = """
      {"outcome":"designed","designDocument":"Use the selected region."}
      """;
  private static final String IMPLEMENT = """
      {"outcome":"implemented","summary":"Saved the region.",
       "proposedMemories":[],"proposedTestableGoals":[]}
      """;

  @TempDir
  Path home;
  private BoardBaseService boards;
  private BoardBaseDbo board;
  private BoardTicketManager tickets;
  private BoardSettingsManager settings;
  private BoardPromptManager prompts;
  private BoardTicketQueue queue;
  private BoardTicketWorkflow workflow;
  private TicketHarnessRunner runner;
  private GitTicketWorkspace git;
  private Harness harness;

  @BeforeEach
  void setUp() throws IOException {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(home.toString(), "");
    boards = registrations(runtime);
    board = register(boards, "one", "checkout");
    harness = mock(Harness.class);
    when(harness.id()).thenReturn(ENGINE.harness());
    when(harness.enabled()).thenReturn(true);
    when(harness.runTimeout()).thenReturn(Duration.ofMinutes(1));
    final HarnessRegistry harnesses = new HarnessRegistry(List.of(harness));
    settings = createSettings(runtime, boards, harnesses);
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .deploymentBranch(Optional.of("main")).build());
    final BoardMemoryManager memories = new BoardMemoryManager(boards);
    tickets = new BoardTicketManager(boards, memories, new IdGenerator(), settings,
        new TicketDocuments());
    final PromptCatalog catalog = new PromptCatalog(List.of(
        new PromptDefinition(PromptType.CANCEL, ReplyKind.CANCEL),
        new PromptDefinition(PromptType.DESIGN, ReplyKind.DESIGN),
        new PromptDefinition(PromptType.IMPLEMENTATION, ReplyKind.IMPLEMENTATION),
        new PromptDefinition(PromptType.IMPLEMENTATION_RESUME, ReplyKind.IMPLEMENTATION)));
    prompts = new BoardPromptManager(boards, new AppPromptService(runtime, catalog), tickets,
        memories, settings, catalog, new PromptContracts(), harnesses);
    runner = new TicketHarnessRunner(harnesses, runtime, boards);
    final TicketStepAttempts attempts = new TicketStepAttempts(prompts, runner);
    final TicketStepHistory history = new TicketStepHistory(prompts);
    final TicketStageHooks hooks = new TicketStageHooks(createHookSettings(boards), settings,
        runtime);
    final TicketCleanupPolicy cleanup = new TicketCleanupPolicy(settings, harnesses);
    final BoardTicketCancellation cancellation =
        new BoardTicketCancellation(cleanup, prompts, runner, hooks);
    git = mock(GitTicketWorkspace.class);
    when(git.open(any(), any(), anyString(), eq("main"))).thenAnswer(call ->
        new Checkout(Files.createDirectories(call.getArgument(1)), call.getArgument(2), "head",
            "base"));
    workflow = new BoardTicketWorkflow(boards, new TicketDesign(attempts, history, hooks),
        new TicketImplementation(settings, attempts, history, hooks, git, runtime), cancellation);
    queue = new BoardTicketQueue(boards, tickets, settings, cleanup, harnesses);
  }

  @Test
  void recordsACleanupFailureWithoutInvokingTheHarnessForABoardBranch() throws IOException {
    when(harness.supportsRepositoryCleanup()).thenReturn(true);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo ticket = store.tickets().saveTicket(create(store, TicketPriority.MEDIUM)
        .toBuilder().status(TicketStatus.RUNNING).ready(false)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .testingBranch(Optional.of(TicketBranchName.NAMESPACE + ticket.id().value()))
        .deploymentBranch(Optional.of("main"))
        .suggestedWithdrawTicketEngine(Optional.of(ENGINE)).build());
    final TicketInputDbo round = store.input().request(ticket.id(), ticket.version(), "Which?");
    store.cancellations().request(ticket.id(), ticket.version(), round.id(), "Reviewer");

    run(next(""));

    verify(harness, never()).start(any());
    assertThat(store.cancellations().current(ticket.id())).get().satisfies(job -> {
      assertThat(job.state()).isEqualTo(State.FAILED);
      assertThat(job.exchange()).isPresent();
      assertThat(job.explanation()).contains("The ticket branch matches a board branch");
    });
    assertThat(store.metadata(ticket.id()).status()).isEqualTo(TicketStatus.RUNNING);
  }

  @Test
  void consumesReadyPausesForInputAndHandsOffAnUnreadyManualTest() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo ticket = create(store, TicketPriority.MEDIUM);
    final TicketId id = ticket.id();
    final List<HarnessRequest> sent = new ArrayList<>();
    when(harness.start(any())).thenAnswer(call -> {
      assertThat(store.metadata(id).ready()).isFalse();
      final HarnessRequest request = call.getArgument(0);
      sent.add(request);
      return completed(switch (sent.size()) {
        case 1 -> QUESTION;
        case 2 -> DESIGN;
        case 3 -> IMPLEMENT;
        default -> throw new AssertionError("Unexpected harness attempt");
      });
    });

    run(next(""));
    final TicketInputDbo round = store.input().current(id).orElseThrow();
    assertThat(store.leases().current(id)).isEmpty();
    assertThat(queue.scan(settings.loadScheduling(), Instant.now(), key -> false)).isEmpty();
    store.input().answer(id, round.ticketVersion(), round.id(), "Europe");
    assertThat(store.metadata(id).ready()).isTrue();
    run(next(""));

    assertThat(sent).extracting(HarnessRequest::access)
        .containsExactly(Access.READ_ONLY, Access.READ_ONLY, Access.WORKSPACE_WRITE);
    assertThat(sent.get(1).prompt()).contains("Europe", "Found the settings.");
    assertThat(sent.get(2).prompt()).contains("Use the selected region.");
    assertThat(store.prompts().history(id)).extracting(TicketPromptExchange::request)
        .extracting(TicketPromptExchange.Request::type)
        .containsExactly(PromptType.DESIGN, PromptType.DESIGN, PromptType.IMPLEMENTATION);
    assertThat(store.design().getDesignDocument(id)).contains("Use the selected region.");
    assertThat(store.metadata(id).status()).isSameAs(TicketStatus.TEST);
    assertThat(store.metadata(id).ready()).isFalse();
    assertThat(store.metadata(id).responseVersion()).isOne();
    verify(git).publish(eq(boards.checkoutDirectory(board)), any(), anyString());
  }

  @Test
  void takesOverOnlyAfterExpiryAndReusesASavedDesign() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo running = store.tickets().saveTicket(create(store, TicketPriority.LOW)
        .toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).ready(false).build());
    final TicketLeaseDbo previous = store.leases()
        .claim(running.metadata(), UUID.randomUUID(), Instant.now()).orElseThrow();
    final RenderedPrompt prompt = prompts.forBoard(board).render(PromptType.DESIGN,
        new PromptInput.Saved(running.id()));
    final TicketPromptRequestDbo request =
        store.startWork(running.id(), running.version(), ENGINE, prompt);
    new TicketExecution(board, store, previous).record(new TicketPromptResponseDbo(
        request.ticketId(), request.id(), true, DESIGN, request.timestamp(), Optional.empty(),
        Optional.empty(), Optional.empty()));
    final TicketDbo emergency = create(store, TicketPriority.EMERGENCY);
    assertThat(next("").ticket().id()).isEqualTo(emergency.id());
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest invocation = call.getArgument(0);
      assertThat(invocation.access()).isEqualTo(Access.WORKSPACE_WRITE);
      return completed(IMPLEMENT);
    });
    final TicketWorkCandidate expired = TicketWorkOrder.next(queue.scan(settings.loadScheduling(),
        Instant.now().plusSeconds(301), key -> false), "").orElseThrow();
    assertThat(expired.tier()).isEqualTo(Tier.RECOVERY);
    assertThat(expired.ticket().id()).isEqualTo(running.id());
    run(expired);

    assertThat(store.metadata(running.id()).status()).isSameAs(TicketStatus.TEST);
    assertThat(store.prompts().history(running.id())).hasSize(2);
    assertThatThrownBy(() -> store.leases().check(previous))
        .isInstanceOf(TicketOptimisticLockingException.class);
  }

  @Test
  void recoversAnInterruptedImplementationResumeWithTheRecordedProgress() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo ticket = create(store, TicketPriority.HIGH);
    final List<HarnessRequest> sent = new ArrayList<>();
    when(harness.start(any())).thenAnswer(call -> {
      sent.add(call.getArgument(0));
      return completed(switch (sent.size()) {
        case 1 -> DESIGN;
        case 2 -> QUESTION;
        case 3 -> IMPLEMENT;
        default -> throw new AssertionError("Unexpected harness attempt");
      });
    });
    run(next(""));
    final TicketInputDbo stopped = store.input().current(ticket.id()).orElseThrow();
    final TicketInputDbo answered = store.input().answer(ticket.id(), stopped.ticketVersion(),
        stopped.id(), "Europe");
    final TicketInputDbo resumed =
        store.input().resume(ticket.id(), answered.ticketVersion(), answered.id());
    final RenderedPrompt incomplete = prompts.forBoard(board).render(PromptType.IMPLEMENTATION_RESUME,
        new PromptInput.Saved(ticket.id()));
    store.startWork(ticket.id(), resumed.ticketVersion(), ENGINE, incomplete);
    final TicketWorkCandidate recovered = TicketWorkOrder.next(queue.scan(settings.loadScheduling(),
        Instant.now().plusSeconds(301), key -> false), "").orElseThrow();
    assertThat(recovered.tier()).isEqualTo(Tier.RECOVERY);
    run(recovered);

    assertThat(sent.get(2).workspace()).isEqualTo(sent.get(1).workspace());
    assertThat(sent.get(2).prompt()).contains("Resume the existing implementation",
        "Found the settings.", "Europe");
    assertThat(store.prompts().history(ticket.id()).getLast().request().type())
        .isEqualTo(PromptType.IMPLEMENTATION_RESUME);
    assertThat(store.metadata(ticket.id()).status()).isSameAs(TicketStatus.TEST);
  }

  @Test
  void rotatesNormalWorkAcrossBoardsAndPrefersEmergencyInput() throws IOException {
    final TicketGitRepoStorage first = tickets.forBoard(board);
    final BoardBaseDbo another = register(boards, "two", "checkout");
    final TicketGitRepoStorage second = tickets.forBoard(another);
    final TicketDbo high = create(first, TicketPriority.HIGH);
    create(first, TicketPriority.MEDIUM);
    final TicketDbo low = create(second, TicketPriority.LOW);
    assertThat(next("").ticket().id()).isEqualTo(high.id());
    assertThat(next(board.id()).ticket().id()).isEqualTo(low.id());
    final TicketDbo emergency = create(second, TicketPriority.EMERGENCY);
    assertThat(next("").ticket().id()).isEqualTo(emergency.id());
    final TicketDbo waiting = storeReadyInterview(first, TicketPriority.EMERGENCY);
    assertThat(next("").ticket().id()).isEqualTo(waiting.id());
  }

  @Test
  void limitsActiveWorkAcrossBoardsAndAppliesChangesToTheAppLimit() throws Exception {
    final TicketDbo first = create(tickets.forBoard(board), TicketPriority.HIGH);
    final TicketDbo second = create(tickets.forBoard(register(boards, "two", "checkout")),
        TicketPriority.HIGH);
    final StartupChecks startup = mock(StartupChecks.class);
    when(startup.ready()).thenReturn(true);
    final BoardTicketWorkflow hold = mock(BoardTicketWorkflow.class);
    final CountDownLatch one = new CountDownLatch(1);
    final CountDownLatch two = new CountDownLatch(1);
    final CountDownLatch release = new CountDownLatch(1);
    doAnswer(call -> {
      final TicketExecution execution = call.getArgument(0);
      if (execution.id().equals(first.id())) {
        one.countDown();
      } else if (execution.id().equals(second.id())) {
        two.countDown();
      }
      release.await(5, TimeUnit.SECONDS);
      return null;
    }).when(hold).run(any(), any());
    final BoardTicketEngine engine = new BoardTicketEngine(startup, settings, queue, hold);
    try {
      engine.poll();
      assertThat(one.await(3, TimeUnit.SECONDS)).isTrue();
      engine.poll();
      assertThat(two.getCount()).isOne();
      settings.saveAppSettings(settings.loadAppDefaults().toBuilder().maxParallelism(Optional.of(2))
          .build());
      engine.poll();
      assertThat(two.await(3, TimeUnit.SECONDS)).isTrue();
    } finally {
      release.countDown();
      engine.stop();
    }
  }

  @Test
  void drainKeepsLeasesAliveUntilHarnessRepliesAreSavedAcrossBoards() throws Exception {
    settings.saveAppSettings(settings.loadAppDefaults().toBuilder().maxParallelism(Optional.of(3))
        .build());
    final TicketGitRepoStorage first = tickets.forBoard(board);
    final TicketGitRepoStorage second = tickets.forBoard(register(boards, "two", "checkout"));
    final TicketId one = create(first, TicketPriority.MEDIUM).id();
    final TicketId two = create(second, TicketPriority.MEDIUM).id();
    final CountDownLatch active = new CountDownLatch(2);
    final CompletableFuture<HarnessResult> reply = new CompletableFuture<>();
    final HarnessRun run = mock(HarnessRun.class);
    when(run.completion()).thenReturn(reply);
    when(harness.start(any())).thenAnswer(call -> {
      active.countDown();
      return run;
    });
    final StartupChecks startup = mock(StartupChecks.class);
    when(startup.ready()).thenReturn(true);
    final BoardTicketEngine engine = new BoardTicketEngine(startup, settings, queue, workflow);
    final WorkDrain drain = new WorkDrain(Optional.of(engine), runner);
    try (final ExecutorService waiter = Executors.newVirtualThreadPerTaskExecutor()) {
      try {
        engine.poll();
        assertThat(active.await(5, TimeUnit.SECONDS)).isTrue();
        final Instant heartbeat = first.leases().current(one).orElseThrow().heartbeat();
        final Future<?> stopped = waiter.submit(() -> {
          drain.drain();
          return null;
        });
        await().atMost(Duration.ofSeconds(5)).until(() -> {
          if (!drain.beginWrite()) {
            return true;
          }
          drain.endWrite();
          return false;
        });
        final TicketId queued = create(first, TicketPriority.EMERGENCY).id();
        engine.poll();
        assertThat(first.metadata(queued).ready()).isTrue();
        assertThat(first.leases().current(queued)).isEmpty();
        assertThat(first.leases().current(one).orElseThrow().heartbeat()).isAfter(heartbeat);
        assertThatThrownBy(() -> stopped.get(100, TimeUnit.MILLISECONDS))
            .isInstanceOf(TimeoutException.class);
        reply.complete(new HarnessResult(QUESTION, Optional.of(ENGINE), Optional.empty()));
        stopped.get(5, TimeUnit.SECONDS);
        assertThat(first.input().current(one)).isPresent();
        assertThat(second.input().current(two)).isPresent();
        assertThat(first.leases().current(one)).isEmpty();
        assertThat(second.leases().current(two)).isEmpty();
        verify(run, never()).cancel();
      } finally {
        reply.cancel(false);
        engine.stop();
      }
    }
  }

  @Test
  void drainWaitsForTimedOutHarnessToFinishStoppingAfterTheWorkerReturns() throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId ticket = create(store, TicketPriority.HIGH).id();
    final CompletableFuture<HarnessResult> stopped = new CompletableFuture<>();
    final HarnessRun run = mock(HarnessRun.class);
    when(run.completion()).thenReturn(stopped);
    when(harness.start(any())).thenReturn(run);
    when(harness.runTimeout()).thenReturn(Duration.ofMillis(10));
    run(next(""));
    verify(run).cancel();
    assertThat(store.leases().current(ticket)).isEmpty();
    final WorkDrain drain = new WorkDrain(Optional.empty(), runner);
    try (final ExecutorService waiter = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<?> idle = waiter.submit(() -> {
        drain.drain();
        return null;
      });
      try {
        assertThatThrownBy(() -> idle.get(100, TimeUnit.MILLISECONDS))
            .isInstanceOf(TimeoutException.class);
      } finally {
        stopped.cancel(false);
      }
      idle.get(5, TimeUnit.SECONDS);
    }
  }

  private static TicketDbo storeReadyInterview(TicketGitRepoStorage store, TicketPriority priority) {
    final TicketDbo ticket = store.tickets().saveTicket(create(store, priority).toBuilder()
        .status(TicketStatus.RUNNING).ready(false)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final TicketInputDbo round = store.input().request(ticket.id(), ticket.version(), "Which?");
    store.input().answer(ticket.id(), round.ticketVersion(), round.id(), "This one.");
    return ticket;
  }

  private TicketWorkCandidate next(String after) throws IOException {
    return TicketWorkOrder.next(queue.scan(settings.loadScheduling(), Instant.now(), key -> false),
        after).orElseThrow();
  }

  private void run(TicketWorkCandidate candidate) throws IOException {
    final TicketLeaseDbo lease = candidate.store().leases().claim(candidate.ticket(),
        UUID.randomUUID(), candidate.cutoff()).orElseThrow();
    workflow.run(new TicketExecution(candidate.board(), candidate.store(), lease),
        candidate.ticket());
    candidate.store().leases().release(lease);
  }

  private static TicketDbo create(TicketGitRepoStorage store, TicketPriority priority) {
    return store.tickets().createTicket(new TicketDraft("Use a region", "", priority, true,
        ENGINE, ENGINE));
  }

  private static HarnessRun completed(String reply) {
    return new HarnessRun() {
      @Override
      public CompletionStage<HarnessResult> completion() {
        return CompletableFuture.completedFuture(
            new HarnessResult(reply, Optional.empty(), Optional.empty()));
      }

      @Override
      public void cancel() {
      }
    };
  }
}
