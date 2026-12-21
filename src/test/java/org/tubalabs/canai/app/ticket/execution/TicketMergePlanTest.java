package org.tubalabs.canai.app.ticket.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.GitRemote;
import org.tubalabs.canai.integration.git.MergeRefs;

class TicketMergePlanTest {
  private final BoardBaseService boards = mock(BoardBaseService.class);
  private final GitMerges git = mock(GitMerges.class);
  private final TicketExecution execution = mock(TicketExecution.class);
  private final Path board = Path.of("fixture");
  private final TicketMergePlan plan = new TicketMergePlan(execution, board, boards, git);
  private final MergeRefs refs = new MergeRefs("ticket", "1".repeat(40), "test",
      "2".repeat(40), Optional.empty());
  private final String verified = "3".repeat(40);

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void choosesOneWriterFromVerifiedTargetAndResult(boolean workflows) {
    final BoardBaseDbo registration = BoardBaseDbo.builder().githubInstallationId(42L).build();
    when(execution.board()).thenReturn(registration);
    when(git.changesWorkflows(board, refs.target(), verified)).thenReturn(workflows);
    final GitRemote ordinary = mock(GitRemote.class);
    final GitRemote elevated = mock(GitRemote.class);
    when(boards.publicationRemote(registration)).thenReturn(ordinary);
    when(boards.workflowRemote(registration)).thenReturn(elevated);
    assertThat(plan.writer(refs, verified)).isSameAs(workflows ? elevated : ordinary);
    verify(git).changesWorkflows(board, refs.target(), verified);
    if (workflows) {
      verify(boards, never()).publicationRemote(any());
    } else {
      verify(boards, never()).workflowRemote(any());
    }
  }

  @Test
  void leavesSshPublicationAlone() {
    final BoardBaseDbo registration = new BoardBaseDbo("id", "board", "git@host:repo", "key");
    when(execution.board()).thenReturn(registration);
    final GitRemote writer = mock(GitRemote.class);
    when(boards.publicationRemote(registration)).thenReturn(writer);
    assertThat(plan.writer(refs, verified)).isSameAs(writer);
    verify(git, never()).changesWorkflows(any(), any(), any());
    verify(boards, never()).workflowRemote(any());
  }
}
