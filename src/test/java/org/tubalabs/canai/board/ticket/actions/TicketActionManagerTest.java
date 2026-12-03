package org.tubalabs.canai.board.ticket.actions;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketService;
import org.tubalabs.canai.board.ticket.actions.todo.SetReadyAction;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.integration.ai.EngineChoice;

class TicketActionManagerTest {
  private final TicketActionManager manager = new TicketActionManager(List.of(new SetReadyAction()));
  private final TicketService tickets = mock(TicketService.class);
  private final TicketId id = new TicketId("CA-261128-ABC234");
  private final EngineChoice engine = new EngineChoice("codex", null, null);
  private final TicketDbo original = new TicketDbo(id, 1, "Original", "", TicketPriority.LOW,
      TicketStatus.TODO, Optional.empty(), engine, engine, false,
      OffsetDateTime.parse("2026-11-28T10:00:00Z"), Optional.empty(), 0, "");
  private final TicketActionState shown = new TicketActionState(1, TicketStatus.TODO,
      Optional.empty(), 0, TicketPriority.LOW, false);

  @Test
  void retriesAnOptimisticMismatchWithTheLatestUnrelatedEdit() {
    final TicketDbo changed = original.toBuilder().title("Changed").version(2).build();
    when(tickets.find(id)).thenReturn(Optional.of(original)).thenReturn(Optional.of(changed));
    when(tickets.saveTicket(original.toBuilder().ready(true).build()))
        .thenThrow(new TicketOptimisticLockingException("Concurrent edit"));

    manager.execute(tickets, id, "ready", shown, "true");

    verify(tickets).saveTicket(changed.toBuilder().ready(true).build());
  }

  @Test
  void skipsTheWriteWhenSomeoneElseAlreadyAppliedTheRequestedValue() {
    final TicketDbo ready = original.toBuilder().ready(true).version(2).build();
    when(tickets.find(id)).thenReturn(Optional.of(ready));

    manager.execute(tickets, id, "ready", shown, "true");

    verify(tickets, never()).saveTicket(any());
  }
}
