package org.tubalabs.canai.board.investigation;

import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;

/** Immutable reviewed input, stored separately from the mutable publication receipts. */
record PromotionAttempt(UUID id, List<Item> items) {
  record Item(PromotionDbo receipt, Selection selection) {
  }
}
