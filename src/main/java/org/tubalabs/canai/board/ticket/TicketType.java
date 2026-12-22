package org.tubalabs.canai.board.ticket;

public enum TicketType {
  IMPLEMENTATION,
  MICRO_IMPLEMENTATION,
  MAINTENANCE,
  YOLO,
  DREAMING,
  CODE_HEALTH,
  RELEASE_CANDIDATE;

  public boolean implementation() {
    return standardImplementation() || this == MICRO_IMPLEMENTATION;
  }

  public boolean standardImplementation() {
    return this == IMPLEMENTATION || this == CODE_HEALTH;
  }
}
