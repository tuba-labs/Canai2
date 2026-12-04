package org.tubalabs.canai.board.memories;

public final class MemoryReviewConflict extends IllegalStateException {
  MemoryReviewConflict(String message) {
    super(message);
  }
}
