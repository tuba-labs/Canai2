package org.tubalabs.canai.app.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.McpConnection;

@Timeout(10)
class HarnessRunManagerTest {
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final HarnessRunManager runs = new HarnessRunManager(settings);
  private final Harness first = mock(Harness.class);
  private final Harness second = mock(Harness.class);
  private final HarnessRequest read = request(Access.READ_ONLY);
  private final CompletableFuture<HarnessResult> completion = new CompletableFuture<>();
  private final HarnessRun active = mock(HarnessRun.class);

  @BeforeEach
  void setUp() throws IOException {
    limit(1);
    when(active.completion()).thenReturn(completion);
    when(first.start(read)).thenReturn(active);
    when(second.start(read)).thenReturn(active);
  }

  @Test
  void bindsTheBoardAndRevokesAccessOnCompletionAndLaunchFailure() {
    final BoardMcpAccess access = mock(BoardMcpAccess.class);
    final HarnessRunManager manager = new HarnessRunManager(settings, Optional.of(access));
    final BoardBaseDbo board = new BoardBaseDbo("id", "Board", "git", null);
    final Runnable close = mock(Runnable.class);
    final McpConnection connection = new McpConnection(
        URI.create("http://127.0.0.1:8081/mcp/boards/id"), "fixture", close);
    final Optional<String> revision = Optional.of("b".repeat(40));
    when(access.connect(board, revision)).thenReturn(Optional.of(connection));
    when(first.supportsBoardMcp()).thenReturn(true);
    when(first.start(read.withMcp(connection))).thenReturn(active);
    manager.start(first, read, board, revision).cancel();
    verify(close, never()).run();
    completion.completeExceptionally(new AgentException("cancelled"));
    verify(close).run();
    final Runnable failed = mock(Runnable.class);
    final McpConnection retry = new McpConnection(connection.endpoint(), "another", failed);
    when(access.connect(board, revision)).thenReturn(Optional.of(retry));
    when(first.start(read.withMcp(retry))).thenThrow(new AgentException("cannot start"));
    assertThatThrownBy(() -> manager.start(first, read, board, revision))
        .isInstanceOf(AgentException.class);
    verify(failed).run();
  }

  @Test
  void sharesCapacityAcrossHarnessesUntilCancelledProcessesStop() throws Exception {
    runs.start(first, read).cancel();
    try (final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<HarnessRun> queued = executor.submit(() -> runs.start(second, read));
      try {
        assertThatThrownBy(() -> queued.get(100, TimeUnit.MILLISECONDS))
            .isInstanceOf(TimeoutException.class);
        verify(second, never()).start(read);
        for (final Access access : new Access[]{Access.WORKSPACE_WRITE, Access.REPOSITORY_CLEANUP}) {
          final HarnessRequest write = request(access);
          when(second.start(write)).thenReturn(active);
          assertThat(runs.start(second, write)).isSameAs(active);
        }
      } finally {
        completion.cancel(false);
      }
      assertThat(queued.get(2, TimeUnit.SECONDS)).isSameAs(active);
    }
  }

  @Test
  void appliesIncreasesToWaitersAndDrainsExcessRunsAfterDecreases() throws Exception {
    final HarnessRun another = mock(HarnessRun.class);
    final CompletableFuture<HarnessResult> other = new CompletableFuture<>();
    when(another.completion()).thenReturn(other);
    when(second.start(read)).thenReturn(another);
    runs.start(first, read);
    try (final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      try {
        final Future<HarnessRun> queued = executor.submit(() -> runs.start(second, read));
        assertThatThrownBy(() -> queued.get(100, TimeUnit.MILLISECONDS))
            .isInstanceOf(TimeoutException.class);
        limit(2);
        assertThat(queued.get(3, TimeUnit.SECONDS)).isSameAs(another);
        limit(1);
        completion.completeExceptionally(new AgentException("Failed"));
        final Future<HarnessRun> next = executor.submit(() -> runs.start(first, read));
        assertThatThrownBy(() -> next.get(100, TimeUnit.MILLISECONDS))
            .isInstanceOf(TimeoutException.class);
        other.complete(new HarnessResult("Done", Optional.empty(), Optional.empty()));
        assertThat(next.get(2, TimeUnit.SECONDS)).isSameAs(active);
      } finally {
        completion.cancel(false);
        other.cancel(false);
      }
    }
  }

  @Test
  void launchFailureReleasesCapacityAndInterruptedCallersDoNotLaunch() {
    when(first.start(read)).thenThrow(new AgentException("Launch failed"));
    assertThatThrownBy(() -> runs.start(first, read)).isInstanceOf(AgentException.class);
    runs.start(second, read);
    Thread.currentThread().interrupt();
    try {
      assertThatThrownBy(() -> runs.start(first, read)).isInstanceOf(AgentException.class)
          .hasCauseInstanceOf(InterruptedException.class);
    } finally {
      assertThat(Thread.interrupted()).isTrue();
      completion.cancel(false);
    }
    verify(first).start(read);
  }

  private void limit(int limit) throws IOException {
    when(settings.loadScheduling()).thenReturn(BoardSettingsDbo.builder()
        .readOnlyParallelism(Optional.of(limit)).build());
  }

  private static HarnessRequest request(Access access) {
    return new HarnessRequest(new EngineChoice("test", null, null), "prompt",
        Path.of("workspace"), Path.of("run"), access);
  }
}
