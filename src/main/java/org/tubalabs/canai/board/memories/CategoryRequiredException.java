package org.tubalabs.canai.board.memories;

public final class CategoryRequiredException extends IllegalStateException {
  public CategoryRequiredException() {
    super("Accept or create the category before accepting this finding.");
  }
}
