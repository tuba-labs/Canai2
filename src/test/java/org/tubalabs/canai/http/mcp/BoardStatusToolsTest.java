package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.modelcontextprotocol.spec.McpSchema.TextContent;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.problems.BoardProblemSource;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.app.ticket.execution.DependencyGate.Decision;
import org.tubalabs.canai.app.ticket.execution.TicketProgress;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;

@Tag("automated-integration")
class BoardStatusToolsTest extends TicketRepositoryFixture {
  @Test
  void distinguishesWorkerQueueAndResourceWaitWithoutTouchingTheTickets() throws IOException {
    final TicketId waiting = running();
    final TicketId busy = running();
    final BoardBaseDbo board = new BoardBaseDbo("test", "Board", "", "");
    final BoardTicketManager tickets = mock(BoardTicketManager.class);
    when(tickets.display(board)).thenReturn(store.display());
    final DependencyGate gate = mock(DependencyGate.class);
    final DependencyGate.Snapshot checks = mock(DependencyGate.Snapshot.class);
    when(gate.display(eq(board), any())).thenReturn(checks);
    when(checks.forCard(any())).thenReturn(new Decision("", Decision.State.ALLOWED, List.of(),
        Optional.empty()));
    final TicketProgress progress = mock(TicketProgress.class);
    when(progress.observe(board.id())).thenReturn(Map.of(busy.value(),
        new TicketProgress.Estimate(null, 45, 3, 0)));
    final BoardStatusTools tools = new BoardStatusTools(tickets, gate,
        Optional.of(id -> Set.of(busy)), progress, mock(BoardProblemSource.class));
    final String first = page(tools, board, 0);
    final String second = page(tools, board, 1);
    assertThat(first).contains("\"nextOffset\":1");
    assertThat(first.contains(waiting.value()) ? first : second)
        .contains(waiting.value(), "\"waitingForWorker\":true", "\"workerActive\":false")
        .doesNotContain(busy.value());
    assertThat(first.contains(busy.value()) ? first : second)
        .contains(busy.value(), "\"waitingForWorker\":false", "\"workerActive\":true",
            "\"resourcePosition\":3", "\"progress\":45").doesNotContain(waiting.value());
    assertThat(store.metadata(waiting).version()).isEqualTo(2);
    assertThat(store.metadata(busy).version()).isEqualTo(2);
  }

  private String page(BoardStatusTools tools, BoardBaseDbo board, int offset) {
    return ((TextContent) tools.call(board, "get_board_status", Map.of("limit", 1,
        "offset", offset)).content().getFirst()).text();
  }

  private TicketId running() {
    return store.tickets().saveTicket(create().toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build()).id();
  }
}
