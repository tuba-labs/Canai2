package org.tubalabs.canai.board.ticket;

import java.util.UUID;

/** Identifies the evidence just committed, even when the ticket version did not change. */
public sealed interface TicketWorkflowChange {
  TicketId ticket();

  record Transition(TicketId ticket, long version) implements TicketWorkflowChange {
  }

  record Interview(TicketId ticket, UUID round) implements TicketWorkflowChange {
  }

  record Failure(TicketId ticket, UUID exchange) implements TicketWorkflowChange {
  }
}
