package org.tubalabs.canai.app.board.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.register;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.registrations;
import static org.tubalabs.canai.app.settings.BoardSettingsFixture.configurations;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardConfiguration;
import org.tubalabs.canai.app.settings.BoardConfigurations;
import org.tubalabs.canai.app.settings.BoardSettingsFixture;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.categories.CategoryReview;
import org.tubalabs.canai.board.memories.CategoryConsolidation;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;
import org.tubalabs.canai.board.memories.CategoryRemoval;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryProposal;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.prompts.template.PromptOverrideDbo;
import org.tubalabs.canai.integration.git.BoardHistory;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.OfflineBoardHistory;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.IdGenerator;

class BoardSynchronizationTest {
  @Test
  void pausedBoardCheckpointsLocallyAndChecksConsentAgainOnReconnect(@TempDir Path home)
      throws IOException {
    final BoardBaseService boards = registrations(new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo board = register(boards, "idle", "source");
    final BoardMemoryManager knowledge = new BoardMemoryManager(boards);
    final BoardTicketManager tickets = new BoardTicketManager(boards, knowledge, new IdGenerator(),
        mock(BoardSettingsManager.class), new TicketDocuments(), mock(ModelPricingService.class),
        mock(OperationalAlerts.class), ignored -> {});
    final BoardHistory history = mock(BoardHistory.class);
    final BoardActivity activity = new BoardActivity();
    final BoardSynchronization sync = new BoardSynchronization(activity, boards,
        tickets, knowledge, history, new RestartAdmission(), configurations(boards));
    final Path data = tickets.forBoard(board).checkout();
    final Path consent = data.resolveSibling("share-board-history.txt");
    when(history.checkpoint(data, board.gitPath())).thenReturn("head");
    Files.writeString(consent, board.gitPath());
    activity.pause(board.id());
    sync.synchronize(board);
    verify(history).checkpoint(data, board.gitPath());
    verify(history, never()).synchronize(any(), any(), any());
    Files.delete(consent);
    sync.reconnect(board);
    Files.writeString(consent, "other");
    sync.reconnect(board);
    verify(history, never()).synchronize(any(), any(), any());
    Files.writeString(consent, board.gitPath());
    when(history.synchronize(eq(data), any(), eq("head")))
        .thenThrow(new GitCheckoutException("Offline")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> sync.reconnect(board)).isInstanceOf(IOException.class);
    assertThat(sync.problem(board)).isPresent();
    sync.reconnect(board);
    verify(history, times(2)).synchronize(eq(data), any(), eq("head"));
    assertThat(sync.problem(board)).isEmpty();
  }

  @Test
  void checkpointsPrivatelyUntilDisclosureAndRetriesTheSameHead(@TempDir Path home)
      throws IOException {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(home.toString(), "");
    final BoardBaseService boards = registrations(runtime);
    final BoardBaseDbo board = register(boards, "team", "source");
    final Path data = boards.boardCheckoutDirectory(board);
    final Path consent = data.resolveSibling("share-board-history.txt");
    Files.delete(data.resolveSibling(".configuration.json"));
    final Path legacy = Files.createDirectories(boards.sourceCheckoutDirectory(board)
        .resolve(CanaiDirectory.NAME));
    Files.writeString(legacy.resolve("board-settings.yml"), "testingBranch: test");
    Files.writeString(consent, board.gitPath());
    final BoardSettingsManager settings = BoardSettingsFixture.createSettings(runtime, boards,
        new HarnessRegistry(List.of()));
    final BoardMemoryManager knowledge = new BoardMemoryManager(boards);
    final BoardTicketManager tickets = new BoardTicketManager(boards, knowledge, new IdGenerator(),
        settings, new TicketDocuments(), mock(ModelPricingService.class),
        mock(OperationalAlerts.class), ignored -> {});
    final BoardHistory history = mock(BoardHistory.class);
    final BoardConfigurations configs = mock(BoardConfigurations.class);
    final BoardConfiguration config = settings.configuration(board);
    when(configs.forBoard(board)).thenReturn(config);
    final BoardSynchronization sync = new BoardSynchronization(new BoardActivity(), boards,
        tickets, knowledge, history, new RestartAdmission(), configs);
    when(history.checkpoint(data, board.gitPath())).thenReturn("pending");
    sync.synchronize(board);
    verify(history).checkpoint(data, board.gitPath());
    assertThat(sync.problem(board).orElseThrow().name())
        .contains("Repository readers", "settings", "custom prompts", "earlier revisions");
    settings.confirmConfiguration(board, config.review().revision(), false);
    Files.delete(consent);
    sync.synchronize(board);
    Files.writeString(consent, board.gitPath() + "-other");
    sync.synchronize(board);
    verify(history, times(3)).checkpoint(data, board.gitPath());
    verify(history, never()).synchronize(any(), any(), any());
    Files.writeString(consent, board.gitPath());
    when(history.synchronize(eq(data), any(), eq("pending")))
        .thenThrow(new GitCheckoutException("Offline")).thenReturn(Optional.empty());
    sync.synchronize(board);
    assertThat(sync.problem(board).orElseThrow().name()).contains("Offline");
    sync.synchronize(board);
    verify(history, times(2)).synchronize(eq(data), any(), eq("pending"));
    assertThat(sync.problem(board)).isEmpty();
    final Path file = data.resolve(".canai/board-settings.yml");
    Files.writeString(file, "testingBranch: changed");
    sync.synchronize(board);
    assertThat(sync.problem(board).orElseThrow().name()).contains("Compare both copies");
    assertThat(settings.loadBranches(board).testingBranch()).contains("test");
    assertThat(file).hasContent("testingBranch: changed");
    Files.writeString(data.resolveSibling(".configuration-pending.json"), "interrupted");
    sync.synchronize(board);
    assertThat(sync.problem(board).orElseThrow().name()).contains("Finish or revert");
    verify(history, times(5)).checkpoint(data, board.gitPath());
  }

  @Test
  void waitingCheckpointSeesBothHalvesOfThePromptEdit(@TempDir Path home) throws Exception {
    final BoardBaseService boards = registrations(new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo board = register(boards, "team", "source");
    final BoardMemoryManager knowledge = new BoardMemoryManager(boards);
    final BoardTicketManager tickets = new BoardTicketManager(boards, knowledge, new IdGenerator(),
        mock(BoardSettingsManager.class), new TicketDocuments(), mock(ModelPricingService.class),
        mock(OperationalAlerts.class), ignored -> {});
    final BoardConfigurations configs = configurations(boards);
    final BoardConfiguration config = configs.forBoard(board);
    final BoardHistory history = mock(BoardHistory.class);
    final BoardSynchronization sync = new BoardSynchronization(new BoardActivity(), boards,
        tickets, knowledge, history, new RestartAdmission(), configs);
    final Path data = tickets.forBoard(board).checkout();
    final Path prompts = data.resolve(CanaiDirectory.NAME).resolve("prompts");
    final String name = "category-check.md";
    config.save(name, new PromptOverrideDbo("Previous", "Old base"));
    doAnswer(call -> {
      assertThat(Thread.holdsLock(config)).isTrue();
      assertThat(prompts.resolve(name)).hasContent("Updated");
      assertThat(prompts.resolve(".baselines").resolve(name)).hasContent("New base");
      return "complete";
    }).when(history).checkpoint(data, board.gitPath());
    final FutureTask<Void> checkpoint;
    synchronized (config) {
      checkpoint = waitingSync(sync, board, config);
      config.save(name, new PromptOverrideDbo("Updated", "New base"));
    }
    checkpoint.get(5, TimeUnit.SECONDS);
    verify(history).checkpoint(data, board.gitPath());
    verify(history, never()).synchronize(any(), any(), any());
  }

  @Test
  void waitingCheckpointSeesOnlyTheCompletedCategoryMerge(@TempDir Path home) throws Exception {
    final BoardBaseService boards = registrations(new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo board = register(boards, "merge", "source");
    final BoardMemoryManager knowledge = new BoardMemoryManager(boards);
    final BoardTicketManager tickets = new BoardTicketManager(boards, knowledge, new IdGenerator(),
        mock(BoardSettingsManager.class), new TicketDocuments(), mock(ModelPricingService.class),
        mock(OperationalAlerts.class), ignored -> {});
    final BoardHistory history = mock(BoardHistory.class);
    final BoardSynchronization sync = new BoardSynchronization(new BoardActivity(), boards,
        tickets, knowledge, history, new RestartAdmission(), configurations(boards));
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final Path data = store.checkout();
    Files.writeString(data.resolveSibling("share-board-history.txt"), board.gitPath());
    final MemoryService catalog = knowledge.forBoard(board);
    catalog.createCategory("prompt");
    catalog.createCategory("prompts");
    catalog.saveCategoryInstructions("prompt", "One", "");
    catalog.saveCategoryInstructions("prompts", "Two", "");
    final CategoryConsolidation queue = new CategoryConsolidation(store, catalog);
    final CategoryReview proposal = queue.scan().propose("prompt", "prompts", "Same usage");
    queue.suggest(List.of(proposal));
    when(history.checkpoint(data, board.gitPath())).thenAnswer(call -> {
      assertThat(data.resolve(CanaiDirectory.NAME).resolve("memories/.categories/merge.json"))
          .doesNotExist();
      final MemoryService saved = MemoryService.products(data);
      assertThat(saved.listCategories()).containsExactly("prompt");
      assertThat(saved.aliases().targets()).isEmpty();
      assertThat(saved.categoryInstructions(List.of("prompt")))
          .containsExactly(new CategoryInstructionsDbo("prompt", "Resolved"));
      return "complete";
    });
    final FutureTask<Void> checkpoint;
    synchronized (catalog) {
      checkpoint = waitingSync(sync, board, catalog);
      queue.approve(proposal.proposal().id(), "prompt", "Resolved");
    }
    checkpoint.get(5, TimeUnit.SECONDS);
    verify(history).synchronize(eq(data), any(), eq("complete"));
    assertThat(sync.problem(board)).isEmpty();
  }

  @Test
  void waitingCheckpointSkipsFailedRemovalAndSeesTheCompleteRetry(@TempDir Path home)
      throws Exception {
    final BoardBaseService boards = registrations(new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo board = register(boards, "removal", "source");
    final BoardMemoryManager knowledge = new BoardMemoryManager(boards);
    final BoardTicketManager tickets = new BoardTicketManager(boards, knowledge, new IdGenerator(),
        mock(BoardSettingsManager.class), new TicketDocuments(), mock(ModelPricingService.class),
        mock(OperationalAlerts.class), ignored -> {});
    final BoardHistory history = mock(BoardHistory.class);
    final BoardSynchronization sync = new BoardSynchronization(new BoardActivity(), boards,
        tickets, knowledge, history, new RestartAdmission(), configurations(boards));
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final Path data = store.checkout();
    Files.writeString(data.resolveSibling("share-board-history.txt"), board.gitPath());
    final MemoryService catalog = knowledge.forBoard(board);
    final MemoryDbo product = catalog.createProduct("Rule", List.of("UI"), "Body");
    knowledge.lessonsForBoard(board).create("Advice", "Details", List.of("UI"), Optional.empty());
    final CategoryRemoval removal = new CategoryRemoval(store, catalog);
    final String revision = removal.review("UI").revision();
    final Path categories = data.resolve(CanaiDirectory.NAME).resolve("memories/.categories.yml");
    final FutureTask<Void> failed;
    synchronized (catalog) {
      failed = waitingSync(sync, board, catalog);
      Files.writeString(categories, "[");
      assertThatThrownBy(() -> removal.remove("UI", revision, Optional.of("New")))
          .isInstanceOf(IOException.class);
      assertThat(catalog.refreshRequired()).isTrue();
    }
    failed.get(5, TimeUnit.SECONDS);
    verify(history, never()).checkpoint(any(), any());

    Files.delete(categories);
    catalog.refresh();
    when(history.checkpoint(data, board.gitPath())).thenAnswer(call -> {
      assertThat(catalog.listCategories()).containsExactly("New");
      assertThat(catalog.find(product.entryId()).orElseThrow().category()).containsExactly("New");
      assertThat(knowledge.lessonsForBoard(board).byCategory("New")).hasSize(1);
      assertThat(categories.resolveSibling(".categories/removal.yml")).doesNotExist();
      return "complete";
    });
    final FutureTask<Void> retry;
    synchronized (catalog) {
      retry = waitingSync(sync, board, catalog);
      removal.remove("UI", revision, Optional.of("New"));
    }
    retry.get(5, TimeUnit.SECONDS);
    verify(history).synchronize(eq(data), any(), eq("complete"));
    assertThat(sync.problem(board)).isEmpty();
  }

  private FutureTask<Void> waitingSync(BoardSynchronization sync, BoardBaseDbo board,
      Object lock) {
    final FutureTask<Void> task = new FutureTask<>(() -> sync.synchronize(board), null);
    final Thread worker = Thread.ofPlatform().daemon().start(task);
    final ThreadMXBean threads = ManagementFactory.getThreadMXBean();
    final long owner = Thread.currentThread().threadId();
    await().pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(1)).until(() -> {
      final ThreadInfo info = threads.getThreadInfo(worker.threadId());
      return info != null && info.getThreadState() == Thread.State.BLOCKED
          && info.getLockOwnerId() == owner
          && info.getLockInfo().getIdentityHashCode() == System.identityHashCode(lock);
    });
    return task;
  }

  @Test
  void publishesBothIndexesAfterIncomingAdvance(@TempDir Path home) throws Exception {
    final BoardBaseService boards = registrations(new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo board = register(boards, "one", "source");
    final BoardMemoryManager knowledge = new BoardMemoryManager(boards);
    final BoardTicketManager tickets = new BoardTicketManager(boards, knowledge, new IdGenerator(),
        mock(BoardSettingsManager.class), new TicketDocuments(), mock(ModelPricingService.class),
        mock(OperationalAlerts.class), ignored -> {});
    final OfflineBoardHistory remote = new OfflineBoardHistory();
    final BoardHistory history = mock(BoardHistory.class, delegatesTo(remote.history));
    final BoardSynchronization sync = new BoardSynchronization(new BoardActivity(), boards,
        tickets, knowledge, history, new RestartAdmission(), configurations(boards));
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final Path data = store.checkout();
    Files.writeString(data.resolveSibling("share-board-history.txt"), board.gitPath());
    final EngineChoice engine = new EngineChoice("fixture", null, null);
    final TicketDraft draft = new TicketDraft("Example", "", TicketPriority.LOW, false,
        engine, engine);
    final TicketDbo move = store.tickets().createTicket(draft);
    final TicketDbo remove = store.tickets().createTicket(draft);
    final TicketGitRepoStorage previous = store.display();
    final String local = remote.history.checkpoint(data, board.gitPath());
    final String head = remote.remoteChange();
    try (final DisplayChanges.Subscription watch = tickets.changes().subscribe(Set.of(board.id()))) {
      doAnswer(call -> {
        remote.history.advance(data, local, head);
        final TicketGitRepoStorage incoming = new TicketGitRepoStorage(data, new IdGenerator(),
            Clock.systemUTC(), () -> null);
        incoming.tickets().saveTicket(move.toBuilder().status(TicketStatus.DONE).build());
        incoming.deletion().delete(remove.id(), remove.version(), ignored -> {});
        incoming.tickets().createTicket(draft.toBuilder().title("Incoming").build());
        assertThat(store.display().tickets().listActive()).hasSize(2);
        assertThat(watch.await(0)).isFalse();
        return null;
      }).when(history).advance(data, local, head);
      sync.synchronize(board);
      assertThat(watch.await(0)).isTrue();
    }
    verify(history).checkpoint(data, board.gitPath());
    verify(history).synchronize(eq(data), any(), eq(local));
    assertThat(sync.problem(board)).isEmpty();
    assertThat(store.display().tickets().listActive()).singleElement()
        .satisfies(ticket -> assertThat(ticket.title()).isEqualTo("Incoming"));
    assertThat(store.display().metadata(move.id()).status()).isEqualTo(TicketStatus.DONE);
    assertThat(store.display().tickets().find(remove.id())).isEmpty();
    assertThat(previous.tickets().find(remove.id())).contains(remove);
  }

  @Test
  void retriesFailedCatalogRebuildBeforeCheckpointWithoutAnotherAdvance(@TempDir Path home)
      throws IOException {
    final BoardBaseService boards = registrations(new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo board = register(boards, "retry", "source");
    final BoardMemoryManager knowledge = new BoardMemoryManager(boards);
    final BoardTicketManager tickets = new BoardTicketManager(boards, knowledge, new IdGenerator(),
        mock(BoardSettingsManager.class), new TicketDocuments(), mock(ModelPricingService.class),
        mock(OperationalAlerts.class), ignored -> {});
    final OfflineBoardHistory remote = new OfflineBoardHistory();
    final BoardHistory history = mock(BoardHistory.class, delegatesTo(remote.history));
    final BoardSynchronization sync = new BoardSynchronization(new BoardActivity(), boards,
        tickets, knowledge, history, new RestartAdmission(), configurations(boards));
    final Path data = tickets.forBoard(board).checkout();
    Files.writeString(data.resolveSibling("share-board-history.txt"), board.gitPath());
    final MemoryService catalog = knowledge.forBoard(board);
    final Path broken = data.resolve(CanaiDirectory.NAME).resolve("memories/.categories.yml");
    final String local = remote.history.checkpoint(data, board.gitPath());
    final String head = remote.remoteChange();
    doAnswer(call -> {
      remote.history.advance(data, local, head);
      final BoardMemoryManager incoming = new BoardMemoryManager(boards);
      incoming.forBoard(board).createProduct("Policy", List.of("UI"), "Rule");
      incoming.lessonsForBoard(board).create("Advice", "Test", List.of("QA"), Optional.empty());
      incoming.suggestionsForBoard(board).submit(new MemoryProposal.Create("new.md",
          List.of("Other"), "Proposal"), Optional.empty());
      Files.writeString(broken, "[");
      return null;
    }).when(history).advance(data, local, head);
    sync.synchronize(board);
    assertThat(sync.problem(board)).isPresent();
    assertThat(catalog.listCategories()).isEmpty();
    assertThat(knowledge.lessonsForBoard(board).list()).isEmpty();
    assertThat(knowledge.suggestionsForBoard(board).queue().size()).isZero();
    sync.synchronize(board);
    assertThat(sync.problem(board)).isPresent();
    verify(history).checkpoint(data, board.gitPath());
    Files.writeString(broken, "categories: [Empty]\n");
    sync.synchronize(board);
    verify(history).advance(data, local, head);
    verify(history).synchronize(eq(data), any(), eq(head));
    assertThat(sync.problem(board)).isEmpty();
    assertThat(catalog.listCategories()).containsExactly("Empty", "QA", "UI");
    assertThat(knowledge.lessonsForBoard(board).list()).hasSize(1);
    assertThat(knowledge.suggestionsForBoard(board).queue().size()).isOne();
  }

  @Test
  void reportsOnlyTheAffectedBoardUntilPublicationRecovers(@TempDir Path home) throws IOException {
    final BoardBaseService boards = registrations(new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo one = register(boards, "one", "source");
    final BoardBaseDbo two = register(boards, "two", "source");
    final BoardMemoryManager knowledge = new BoardMemoryManager(boards);
    final BoardTicketManager tickets = new BoardTicketManager(boards, knowledge,
        instant -> new TicketId("CA-261128-ABC234"), mock(BoardSettingsManager.class),
        new TicketDocuments(), mock(ModelPricingService.class), mock(OperationalAlerts.class),
        ignored -> {});
    final BoardHistory history = mock(BoardHistory.class);
    final BoardSynchronization sync = new BoardSynchronization(new BoardActivity(), boards,
        tickets, knowledge, history, new RestartAdmission(), configurations(boards));
    final BoardTicketProblems problems = new BoardTicketProblems(boards, knowledge, tickets,
        Optional.of(sync));
    final Path data = boards.boardCheckoutDirectory(one);
    final String head = "a".repeat(40);
    when(history.checkpoint(data, one.gitPath())).thenReturn(head);

    sync.synchronize(one);
    verify(history, never()).synchronize(any(), any(), any());
    assertThat(problems.forBoard(one)).singleElement().satisfies(problem ->
        assertThat(problem.name()).contains("history stays local"));
    assertThat(problems.forBoard(two)).isEmpty();

    Files.writeString(data.resolveSibling("share-board-history.txt"), one.gitPath());
    when(history.synchronize(eq(data), any(), eq(head)))
        .thenThrow(new GitCheckoutException("Divergent histories")).thenReturn(Optional.empty());
    sync.synchronize(one);
    assertThat(problems.problems()).singleElement().satisfies(problem -> {
      assertThat(problem.problemId()).isEqualTo("one/board-history");
      assertThat(problem.name()).contains("Divergent histories");
    });
    assertThat(problems.forBoard(two)).isEmpty();

    sync.synchronize(one);
    assertThat(problems.forBoard(one)).isEmpty();
  }
}
