package org.tubalabs.canai.board.ticket;

public enum TicketType {
  IMPLEMENTATION,
  MICRO_IMPLEMENTATION,
  MAINTENANCE,
  YOLO,
  DREAMING,
  RELEASE_CANDIDATE;

  public boolean implementation() {
    return this == IMPLEMENTATION || this == MICRO_IMPLEMENTATION;
  }
}
