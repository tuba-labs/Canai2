package org.tubalabs.canai.board.ticket;

import java.time.Instant;

/**
 * Supplies full-ID candidates. The ticket repository reserves each candidate at creation.
 */
@FunctionalInterface
public interface TicketIdGenerator {
  TicketId generateTicketId(Instant date);
}
