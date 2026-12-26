package org.tubalabs.canai.app.ticket.cleanup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TestResolution;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.git.GitWorkspaceCleanup;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.integration.git.WorkspacePool;

@Tag("automated-integration")
@Timeout(15)
class TicketWorkspaceCleanupTest extends TicketRepositoryFixture {
  private final BoardBaseDbo board = new BoardBaseDbo("team", "Team", "local", null);
  private final GitWorkspaceCleanup git = mock(GitWorkspaceCleanup.class);
  private TicketWorkspaceCleanup cleanup;
  private TicketDbo running;
  private UUID goal;
  private Path workspace;

  @BeforeEach
  void prepare() throws IOException {
    final BoardBaseService boards = mock(BoardBaseService.class);
    when(boards.sourceCheckoutDirectory(board)).thenReturn(checkout);
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(checkout.toString(), "");
    final WorkspacePools pools = mock(WorkspacePools.class);
    when(pools.forBoard(board, checkout)).thenReturn(
        new WorkspacePool(runtime.runs().resolve(board.id()), checkout, board.gitPath(), 1,
            mock(WorkspacePool.Trust.class)));
    cleanup = new TicketWorkspaceCleanup(runtime, boards, Optional.empty(), new RestartAdmission(),
        git, pools);
    final TicketDbo ticket = create();
    goal = store.goals().add(ticket.id(), 1, "Tester", "Check").id();
    workspace = Files.createDirectories(runtime.runs().resolve(board.id())
        .resolve(ticket.id().value()).resolve("workspace"));
    final MergeRefs refs = new MergeRefs(TicketBranchName.forTicket(ticket.metadata()),
        "a".repeat(40), "test", "b".repeat(40), Optional.empty());
    running = store.beginIntegration(ticket.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build(),
        new TicketMergeDbo(ticket.id(), TicketMergeDbo.key(ticket.id()), refs.source(),
            Optional.of(refs), Optional.of("c".repeat(40))));
  }

  @Test
  void prePushCheckpointAndStatusAloneAreInsufficient() throws IOException {
    store.tickets().saveTicket(running.toBuilder().status(TicketStatus.TEST)
        .ticketSubState(Optional.empty()).ready(false).build());
    cleanup.scan(board, store);
    verify(git, never()).retire(any(), any(), any(), any());
  }

  @Test
  void fixWaitsForRenameButCanProceedDuringDisposal() throws Exception {
    final TicketDbo testing = store.beginManualTest(running);
    store.testResponses().record(testing.id(), goal, 1, "Tester", TestResult.FAILED, "Fix");
    final Path retired = workspace.resolveSibling("retired");
    final FutureTask<Path> fix = new FutureTask<>(() -> {
      TestResolution.FIX.queue(store, testing.id(), testing.version(), 1);
      assertThat(retired).isDirectory();
      return Files.createDirectory(workspace);
    });
    doAnswer(call -> {
      final Thread request = Thread.startVirtualThread(fix);
      await().pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(1))
          .until(() -> fix.isDone() || request.getState() == Thread.State.WAITING);
      assertThat(fix.isDone()).isFalse();
      Files.move(workspace, retired);
      return null;
    }).when(git).retire(any(), any(), any(), any());
    doAnswer(call -> {
      assertThat(fix.get(5, TimeUnit.SECONDS)).isDirectory();
      Files.delete(retired);
      return null;
    }).doNothing().when(git).purge(workspace.getParent());
    cleanup.scan(board, store);
    assertThat(fix.isDone()).isTrue();
    assertThat(fix.get()).isDirectory();
    assertThat(retired).doesNotExist();
    verify(git).purge(workspace.getParent());
    assertThat(store.metadata(testing.id()).status()).isEqualTo(TicketStatus.RUNNING);
    cleanup.scan(board, store);
    assertThat(workspace).isDirectory();
    verify(git).retire(any(), any(), any(), any());
  }
}
