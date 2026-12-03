package org.tubalabs.canai.board.ticket.input;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;

/** Questions are issued and answered as a batch through TicketInputService. */
public interface TicketInputQuestionService {
  Optional<TicketInputQuestionDbo> find(TicketId ticket, UUID round, UUID question);

  /** Returns the questions and their exact answers in the order they were asked. */
  List<TicketInputQuestionDbo> list(TicketId ticket, UUID round);
}
