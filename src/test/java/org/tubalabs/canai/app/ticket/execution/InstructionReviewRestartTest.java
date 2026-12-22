package org.tubalabs.canai.app.ticket.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.compatibility.InstructionReview;
import org.tubalabs.canai.app.compatibility.RepositoryDiscovery;
import org.tubalabs.canai.app.jobs.BoardJob;
import org.tubalabs.canai.app.jobs.BoardJobs;
import org.tubalabs.canai.app.jobs.JobHistory;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.BoardSkills;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.CacheLifetimesDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.git.GitDocuments;
import org.tubalabs.canai.integration.git.GitSkills.Target;

@Tag("automated-integration")
@Timeout(15)
class InstructionReviewRestartTest {
  private final BoardBaseDbo board = new BoardBaseDbo("shop", "Shop", "git", null);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final RestartAdmission admission = new RestartAdmission();
  private final BoardMcpAccess access = new BoardMcpAccess(id -> Optional.of(board), null, null);
  private final HarnessRunManager runs = new HarnessRunManager(settings, Optional.of(access));
  private final JobHistory history = new JobHistory();
  private final Harness harness = mock(Harness.class);
  private final HarnessRun run = mock(HarnessRun.class);
  private final CompletableFuture<HarnessResult> completion = new CompletableFuture<>();

  private enum Restart {
    HANDOVER, AGENT_UPGRADE, SHUTDOWN
  }

  @ParameterizedTest
  @EnumSource(Restart.class)
  void cancelsScheduledReviewAndWaitsForExit(Restart restart,
      @TempDir Path home) throws Exception {
    final InstructionReview review = review(home);
    final BoardJobs jobs = new BoardJobs(history, admission, review, settings,
        null, null, null, null, null, null, null);
    final JobHistory.History checks = history.forJob(board, BoardJob.COMPATIBILITY);
    final WorkDrain drain = new WorkDrain(Optional.empty(), admission, runs, List.of());
    final CountDownLatch started = new CountDownLatch(1);
    when(run.completion()).thenReturn(completion);
    when(harness.start(any())).thenAnswer(invocation -> {
      started.countDown();
      return run;
    });
    final FutureTask<Void> preparing = new FutureTask<>(() -> {
      switch (restart) {
        case HANDOVER -> drain.prepare();
        case AGENT_UPGRADE -> drain.prepareStop();
        case SHUTDOWN -> drain.drain();
      }
      return null;
    });
    try {
      jobs.start(board, BoardJob.COMPATIBILITY, false);
      assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
      Thread.startVirtualThread(preparing);
      await().atMost(5, TimeUnit.SECONDS).until(() -> !checks.running());
      verify(run).cancel();
      assertThat(preparing.isDone()).isFalse();
      assertThat(checks.list()).isEmpty();
      assertThat(checks.due(Instant.now(), 3600)).isTrue();
      assertThat(review.latest(board)).isNull();
    } finally {
      completion.cancel(false);
    }
    preparing.get(2, TimeUnit.SECONDS);
  }

  private InstructionReview review(Path home) throws IOException {
    final BoardSkills skills = mock(BoardSkills.class);
    final BoardMemoryManager memories = mock(BoardMemoryManager.class);
    final GitDocuments git = mock(GitDocuments.class);
    final EngineChoice engine = new EngineChoice("test", null, null);
    when(settings.loadTicketDefaults(board)).thenReturn(BoardSettingsDbo.builder()
        .suggestedDesignEngine(Optional.of(engine)).build());
    when(settings.loadScheduling()).thenReturn(BoardSettingsDbo.builder()
        .readOnlyParallelism(Optional.of(1)).build());
    when(settings.cacheLifetimes(board)).thenReturn(CacheLifetimesDbo.DEFAULTS);
    when(memories.forBoard(board)).thenReturn(MemoryService.products(home));
    when(skills.testing(board)).thenReturn(new Target(home, null, "test"));
    access.listening(8080);
    when(git.tree(any())).thenReturn(new GitDocuments.Tree("a".repeat(40),
        Map.of("AGENTS.md", new GitDocuments.Blob("100644", "123"))));
    when(harness.id()).thenReturn(engine.harness());
    when(harness.enabled()).thenReturn(true);
    when(harness.supportsBoardMcp()).thenReturn(true);
    when(harness.runTimeout()).thenReturn(Duration.ofHours(10));
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", home.toString());
    final RepositoryDiscovery discovery = new RepositoryDiscovery(admission,
        new HarnessRegistry(List.of(harness)), runtime, runs, git);
    return new InstructionReview(skills, settings, memories, git, discovery);
  }
}
