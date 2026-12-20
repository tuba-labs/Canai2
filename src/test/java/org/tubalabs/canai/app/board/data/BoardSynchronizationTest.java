package org.tubalabs.canai.app.board.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.register;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.registrations;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.integration.git.BoardHistory;
import org.tubalabs.canai.integration.git.GitCheckoutException;

class BoardSynchronizationTest {
  @Test
  void reportsOnlyTheAffectedBoardUntilPublicationRecovers(@TempDir Path home) throws IOException {
    final BoardBaseService boards = registrations(new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo one = register(boards, "one", "source");
    final BoardBaseDbo two = register(boards, "two", "source");
    final BoardMemoryManager knowledge = new BoardMemoryManager(boards);
    final BoardTicketManager tickets = new BoardTicketManager(boards, knowledge,
        instant -> new TicketId("CA-261128-ABC234"), mock(BoardSettingsManager.class),
        new TicketDocuments(), mock(ModelPricingService.class), mock(OperationalAlerts.class));
    final BoardHistory history = mock(BoardHistory.class);
    final BoardSynchronization sync = new BoardSynchronization(boards, tickets, knowledge, history,
        new RestartAdmission());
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
