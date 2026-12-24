package org.tubalabs.canai.board.ticket.persistence;

/** A recoverable problem with the chosen ticket links. */
public final class InvalidPrerequisite extends IllegalArgumentException {
  InvalidPrerequisite(String message) {
    super(message);
  }
}
