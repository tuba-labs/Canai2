package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;

@Component
@RequiredArgsConstructor
class BoardTicketWorkflow {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();

  private final BoardBaseService boards;
  private final TicketDesign design;
  private final TicketImplementation implementation;
  private final BoardTicketCancellation cancellation;

  void run(TicketExecution execution, TicketMetadata expected) throws IOException {
    TicketExecution.checkInterrupted();
    final Optional<TicketDbo> claimed = execution.owned(() -> begin(execution, expected));
    if (claimed.isEmpty()) {
      return;
    }
    final TicketDbo ticket = claimed.orElseThrow();
    final Path board = boards.checkoutDirectory(execution.board());
    if (ticket.ticketSubState().filter(step -> step == STEPS.CANCELING).isPresent()) {
      cancellation.process(execution, board);
    } else if (ticket.ticketSubState().filter(step -> step == STEPS.IMPLEMENTING).isPresent()
        || (ticket.ticketSubState().filter(step -> step == STEPS.DESIGNING).isPresent()
            && design.run(execution, board, ticket))) {
      implementation.run(execution, board);
    }
  }

  private static Optional<TicketDbo> begin(TicketExecution execution, TicketMetadata expected) {
    final TicketDbo ticket = execution.ticket();
    if (ticket.version() != expected.version()) {
      return Optional.empty();
    }
    if (ticket.status() == TicketStatus.TODO) {
      return Optional.of(execution.store().tickets().saveTicket(ticket.toBuilder()
          .status(TicketStatus.RUNNING).ticketSubState(Optional.of(STEPS.DESIGNING))
          .ready(false).build()));
    }
    execution.store().input().current(ticket.id()).filter(TicketInputDbo::readyToResume)
        .ifPresent(round -> execution.store().input().resume(ticket.id(), ticket.version(),
            round.id()));
    return Optional.of(execution.ticket());
  }
}
