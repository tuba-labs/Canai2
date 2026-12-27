package org.tubalabs.canai.board.memories;

import java.util.Optional;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;

/** A fact keeps its saved label, or follows the text if its label was automatic. */
public final class ProductSummary {
  private ProductSummary() {
  }

  public static String forEdit(Optional<MemoryDbo> saved, String body, String summary,
      boolean forceFact, int factLimit) {
    if (forceFact || MemoryDbo.preview(body).fitsFact(factLimit)) {
      return saved.filter(item -> !item.memorySummary().equals(automatic(item.memory())))
          .map(MemoryDbo::memorySummary).orElseGet(() -> automatic(body));
    }
    return summary.isBlank() ? automatic(body) : summary.strip();
  }

  private static String automatic(String body) {
    final String readable = TicketAttachmentReferences.matcher(body).replaceAll("[attachment]");
    return MemoryDbo.preview(readable).memorySummary();
  }
}
