package org.tubalabs.canai.board.investigation;

import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;

/** Editor snapshot at first send. Independent of the conversation's Expertise selection. */
public record CategoryDraft(String name, String instructions, String color) {
  public CategoryDraft {
    MemoryCategoryName.require(name);
    if (color == null || instructions == null) {
      throw new IllegalArgumentException("Include the editor draft for this category.");
    }
    color = CardTint.fromRgb(color).map(CardTint::rgb).orElse("");
    instructions = EvidenceText.withoutCredentials(instructions.replace("\r\n", "\n"));
  }
}
