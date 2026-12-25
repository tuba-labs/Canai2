package org.tubalabs.canai.app.board.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.restart.RestartAdmission.Phase;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.HookCoverageChanged;
import org.tubalabs.canai.app.ticket.cleanup.TicketWorkspaceCleanup;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.board.CacheLifetimesDbo;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.persistence.files.EventFixture;
import org.tubalabs.canai.tools.IdGenerator;
import org.tubalabs.canai.tools.ManualClock;
import org.tubalabs.canai.tools.ManualExecutor;

@Tag("automated-integration")
@Timeout(15)
class BoardTicketMaintenanceTest extends TicketRepositoryFixture {
  private final BoardBaseDbo board = new BoardBaseDbo("team", "Team", "git", null);
  private final BoardTicketManager tickets = mock(BoardTicketManager.class);
  private final DependencyGate dependencies = mock(DependencyGate.class);
  private final ManualTestHookCoverage hooks = mock(ManualTestHookCoverage.class);
  private final RestartAdmission admission = new RestartAdmission();
  private final ManualClock clock = new ManualClock(CLOCK.instant());
  private final BoardActivity activity = new BoardActivity(clock);
  private final ManualExecutor jobs = new ManualExecutor();
  private final BoardMemoryManager memories = mock(BoardMemoryManager.class);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final TicketWorkspaceCleanup workspaces = mock(TicketWorkspaceCleanup.class);
  private final BoardTicketMaintenance maintenance =
      new BoardTicketMaintenance(tickets, dependencies, hooks, admission, memories, settings,
          workspaces, activity, clock, jobs);

  @Override
  @BeforeEach
  protected void open() throws IOException {
    when(settings.cacheLifetimes(board)).thenReturn(CacheLifetimesDbo.DEFAULTS);
    store = new TicketGitRepoStorage(checkout, new IdGenerator(), clock, () -> DEFAULTS);
    when(tickets.opened()).thenReturn(Map.of(board, store));
    when(hooks.verifyForDisplay(board, store)).thenReturn(true);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void fullExpiryReplacesBothIndexesEvenWhenFileStampsMatch(boolean manual) throws Exception {
    final TicketDbo ticket = create();
    final TicketDbo done = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.DONE).build());
    admission.prepare();
    tick(0, 2);
    final TicketGitRepoStorage pinned = store.display();
    for (final Path path : List.of(active(ticket.id()), archived(done.id()))) {
      final Path text = path.resolve("ticket.jsonl");
      final FileTime stamp = Files.getLastModifiedTime(text);
      Files.writeString(text, Files.readString(text).replace("First", "Third"));
      Files.setLastModifiedTime(text, stamp);
    }
    tick(5, 0);
    assertThat(store.display().description(ticket.id())).startsWith("First");
    if (!manual) {
      when(settings.cacheLifetimes(board)).thenReturn(CacheLifetimesDbo.builder()
          .tickets(8).build());
    }
    tick(7, 0);
    if (manual) {
      maintenance.reloadTickets(board);
    }
    tick(8, 2);
    assertThat(store.display().description(ticket.id())).startsWith("Third");
    assertThat(store.display().description(done.id())).startsWith("Third");
    assertThat(pinned.description(ticket.id())).startsWith("First");
    tick(9, 0);
  }

  @Test
  void manualCoverageExpiresOnlyTheSelectedBoardAndSchedulesANewPass() throws Exception {
    tick(0, 5);
    maintenance.clearCoverage(board.toBuilder().id("other").build());
    tick(1, 0);
    maintenance.clearCoverage(board);
    verify(hooks).invalidate(board);
    when(hooks.verifyForDisplay(board, store)).thenReturn(false, true);
    tick(2, 1);
    verify(hooks, times(2)).verifyForDisplay(board, store);
    tick(3, 1);
    verify(hooks, times(3)).verifyForDisplay(board, store);
    tick(4, 0);
  }

  @Test
  void refreshesCatalogsIndependently() throws Exception {
    final MemoryService catalog = MemoryService.products(checkout);
    final LessonService lessons = new LessonService(checkout, catalog);
    when(memories.catalogs()).thenReturn(Map.of(board, catalog));
    when(settings.cacheLifetimes(board)).thenReturn(CacheLifetimesDbo.builder()
        .knowledge(2).lessons(3).build());
    tick(0, 5);
    final MemoryService external = MemoryService.products(checkout);
    external.createProduct("Policy", List.of("Build"), "Approved");
    new LessonService(checkout, external).create("Tip", "Body", List.of("Tests"),
        Optional.empty());
    tick(1, 0);
    assertThat(catalog.getMemories()).isEmpty();
    tick(2, 1);
    assertThat(catalog.getMemories()).hasSize(1);
    assertThat(lessons.display()).isEmpty();
    tick(3, 1);
    assertThat(lessons.display()).hasSize(1);
    assertThat(catalog.listCategories()).containsExactly("Build", "Tests");
  }

  @Test
  void refreshesActiveAndArchivedTicketsWhileAWorkerDelaysPreparation() throws Exception {
    final TicketDbo ticket = create();
    final TicketDbo done = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.DONE).build());
    final FutureTask<Void> preparing;
    try (final Permit worker = admission.worker().orElseThrow()) {
      admission.beginPreparation();
      assertThat(admission.status().phase()).isEqualTo(Phase.TICKETS);
      preparing = new FutureTask<>(() -> {
        admission.awaitPrepared();
        return null;
      });
      startWaiting(preparing);
      assertThat(admission.worker()).isEmpty();
      assertThat(admission.background()).isEmpty();
      tick(0, 2);
      EventFixture.at(active(ticket.id()).resolve("description.md")).write("External active edit");
      EventFixture.at(archived(done.id()).resolve("description.md")).write("Archive edit");
      tick(4, 0);
      // Retry, dependency, stale warning and workspace intervals, then just before expiry.
      for (final int second : List.of(5, 15, 30, 60, 3595, 3599)) {
        tick(second, 0);
        assertThat(store.display().description(ticket.id())).isEqualTo(ticket.text());
        assertThat(store.display().displayStale()).isFalse();
      }
      assertThat(store.display().description(done.id())).isEqualTo(done.text());
      assertThat(preparing.isDone()).isFalse();
      activity.opened(board.id());
      at(3600);
      maintenance.dispatch();
    }
    try {
      // Neither outstanding scan should keep preparation waiting after the worker exits.
      preparing.get(2, TimeUnit.SECONDS);
      maintenance.dispatch();
      assertThat(jobs.pending()).isEqualTo(2);
    } finally {
      finishJobs();
    }
    assertThat(store.display().description(ticket.id())).isEqualTo("External active edit");
    assertThat(store.display().description(done.id())).isEqualTo("Archive edit");
    tick(3605, 0);
    verifyNoInteractions(dependencies, hooks, workspaces);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void finalRequestWaitsForEitherOutstandingScan(boolean finishActiveFirst) throws Exception {
    admission.prepare();
    maintenance.dispatch();
    assertThat(jobs.pending()).isEqualTo(2);
    admission.request();
    final Runnable active = jobs.take();
    final Runnable archive = jobs.take();
    (finishActiveFirst ? active : archive).run();
    at(300);
    maintenance.dispatch();
    assertThat(jobs.pending()).isZero();
    final FutureTask<Void> idle = new FutureTask<>(() -> {
      admission.awaitIdle();
      return null;
    });
    try {
      startWaiting(idle);
    } finally {
      (finishActiveFirst ? archive : active).run();
    }
    idle.get(2, TimeUnit.SECONDS);
    tick(600, 0);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void failedScansWarnAtThirtySecondsAndClearOnRetry(boolean archive) throws Exception {
    final TicketDbo ticket = archive
        ? store.tickets().saveTicket(create().toBuilder().status(TicketStatus.DONE).build())
        : create();
    final Path directory = archive ? archived(ticket.id()) : active(ticket.id());
    final Path metadata = directory.resolve("ticket.jsonl");
    admission.prepare();
    final byte[] original = Files.readAllBytes(metadata);
    Files.writeString(metadata, "broken");
    tick(0, 2);
    for (int second = 5; second < 30; second += 5) {
      tick(second, 1);
    }
    tick(29, 0);
    assertThat(store.display().displayStale()).isFalse();
    tick(30, 1);
    assertThat(store.display().displayStale()).isTrue();
    assertThat(store.display().tickets().find(ticket.id())).contains(ticket);
    Files.write(metadata, original);
    tick(35, 1);
    assertThat(store.display().displayStale()).isFalse();
  }

  @Test
  void pauseSkipsDisplayJobsButKeepsCleanupWritesAndExplicitScans() throws Exception {
    final TicketDbo ticket = create();
    tick(0, 5);
    at(600);
    assertThat(activity.paused(board.id())).isTrue();
    store.tickets().saveTicket(ticket.toBuilder().title("Saved while paused").build());
    EventFixture.at(active(ticket.id()).resolve("description.md")).write("External edit");
    tick(3600, 1);
    verify(workspaces, times(2)).scan(board, store);
    verify(dependencies).verifyForDisplay(board, store);
    verify(hooks).verifyForDisplay(board, store);
    assertThat(store.display().description(ticket.id())).isEqualTo(ticket.text());
    maintenance.reloadTickets(board);
    tick(3601, 2);
    assertThat(store.display().description(ticket.id())).isEqualTo("External edit");
    assertThat(store.display().metadata(ticket.id()).title()).isEqualTo("Saved while paused");
    assertThat(activity.paused(board.id())).isTrue();
    maintenance.refreshed(board, store);
    activity.opened(board.id());
    tick(3602, 0);
    verify(dependencies, times(2)).verifyForDisplay(board, store);
    verify(hooks, times(2)).verifyForDisplay(board, store);
  }

  @Test
  void schedulesEachJobOncePerCheckoutAfterOwnershipIsAcquired() throws Exception {
    tick(0, 5);
    maintenance.reset();
    open();
    maintenance.dispatch();
    maintenance.dispatch();
    assertThat(jobs.pending()).isEqualTo(5);
    finishJobs();
    verify(dependencies).verifyForDisplay(board, store);
    verify(hooks).verifyForDisplay(board, store);
    tick(4, 0);
    tick(5, 0);
    tick(15, 1);
    maintenance.invalidate(new HookCoverageChanged(board));
    tick(16, 1);
    tick(17, 0);
    when(settings.cacheLifetimes(board)).thenReturn(CacheLifetimesDbo.builder()
        .backgroundStatus(2).build());
    tick(18, 1);
    at(60);
    maintenance.dispatch();
    finishJobs();
    verify(workspaces, times(2)).scan(board, store);
  }

  private void startWaiting(FutureTask<Void> task) {
    final Thread waiter = Thread.startVirtualThread(task);
    await().pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(1))
        .until(() -> task.isDone() || waiter.getState() == Thread.State.WAITING);
    assertThat(task.isDone()).isFalse();
  }

  private void at(int second) {
    clock.advance(Duration.between(clock.instant(), CLOCK.instant().plusSeconds(second)));
  }

  private void tick(int second, int expected) {
    at(second);
    maintenance.dispatch();
    assertThat(jobs.pending()).isEqualTo(expected);
    finishJobs();
  }

  private void finishJobs() {
    while (jobs.pending() > 0) {
      jobs.runNext();
    }
  }
}
