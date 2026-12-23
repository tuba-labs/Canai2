package org.tubalabs.canai.board.investigation;

import java.util.UUID;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.board.memories.CategoryAliases;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;

/** Editor snapshot at first send. Independent of the conversation's Expertise selection. */
public record CategoryDraft(String name, String instructions, String color, UUID categoryId) {
  public CategoryDraft(String name, String instructions, String color) {
    this(name, instructions, color, null);
  }

  public String reference(CategoryAliases index) {
    return categoryId == null ? index.original(name) : categoryId.toString();
  }

  public String label(CategoryAliases index) {
    final String reference = reference(index);
    return index.byId().containsKey(reference) ? index.canonical(reference) : name;
  }

  public CategoryDraft {
    MemoryCategoryName.require(name);
    if (color == null || instructions == null) {
      throw new IllegalArgumentException("Include the editor draft for this category.");
    }
    color = CardTint.fromRgb(color).map(CardTint::rgb).orElse("");
    instructions = EvidenceText.withoutCredentials(instructions.replace("\r\n", "\n"));
  }
}
