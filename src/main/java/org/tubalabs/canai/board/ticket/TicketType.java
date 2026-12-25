package org.tubalabs.canai.board.ticket;

public enum TicketType {
  IMPLEMENTATION,
  SEQUENTIAL,
  TEST_FEATURE,
  MAINTENANCE,
  YOLO,
  DREAMING,
  CODE_HEALTH,
  RELEASE_CANDIDATE;

  public boolean implementation() {
    return this == IMPLEMENTATION || this == SEQUENTIAL || this == CODE_HEALTH;
  }
}
