package org.tubalabs.canai.app.settings;

import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;

public record DreamApprovalDbo(boolean products, boolean lessons, boolean deletions) {
  public boolean allows(DreamFinding item) {
    if (item.action() == Action.REGRESSION || item.removal() && !deletions) {
      return false;
    }
    return switch (item.kind()) {
      case PRODUCT -> products;
      case LESSON -> lessons;
      case CATEGORY -> item.action() == Action.MERGE && deletions;
      case INSTRUCTIONS -> false;
    };
  }
}
