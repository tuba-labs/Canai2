package org.tubalabs.canai.board.knowledge;

/** The proposed changes cannot be applied to this board's approved and published entries. */
public final class KnowledgeConflict extends IllegalArgumentException {
  public KnowledgeConflict(String message) {
    super(message);
  }
}
