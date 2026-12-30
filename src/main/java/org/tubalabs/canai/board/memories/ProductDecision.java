package org.tubalabs.canai.board.memories;

import java.util.List;
import java.util.Objects;
import org.tubalabs.canai.board.InvalidSetting;

/** An explicit human decision. A split of an update never has a default disposition. */
public record ProductDecision(Action action, String revision, boolean confirmDelete,
                              List<String> facts) {
  public enum Action {
    SPLIT, SPLIT_KEEP, SPLIT_DELETE, DELETE
  }

  public ProductDecision {
    if (action == null || revision == null || facts == null
        || facts.stream().anyMatch(Objects::isNull)) {
      throw new IllegalArgumentException("Review the complete decision.");
    }
    facts = List.copyOf(facts);
  }

  boolean deletes() {
    return action == Action.SPLIT_DELETE || action == Action.DELETE;
  }

  void validate(MemoryReview review) {
    if (!review.canSplit() || !review.revision().equals(revision)) {
      throw new MemoryReviewConflict("The proposal or saved entry changed. Refresh the review.");
    }
    if ((action == Action.SPLIT) != review.saved().isEmpty()) {
      throw new InvalidSetting("existing", "Choose whether to keep or delete existing knowledge.");
    }
    if (deletes() != confirmDelete) {
      throw new IllegalArgumentException("Confirm deletion of the existing knowledge.");
    }
    if (action == Action.DELETE ? !facts.isEmpty() : facts.size() < 2) {
      throw new IllegalArgumentException("A split requires at least two facts.");
    }
  }
}
