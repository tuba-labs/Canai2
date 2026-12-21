package org.tubalabs.canai.board.ticket;

import java.util.UUID;

/** The saved operation that currently needs a person or a retry. */
public record TicketBlocker(Kind kind, UUID reference) {
  public enum Kind {
    INTERVIEW, AI_TESTS, INVALID_REPLY, EXECUTION_ERROR
  }
}
