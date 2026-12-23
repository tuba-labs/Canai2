package org.tubalabs.canai.board.ticket.template;

import java.util.List;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;

public record TicketTemplate(TicketTemplateDbo fields, List<String> goals, List<String> categories) {
  public TicketTemplate {
    goals = List.copyOf(goals);
    categories = List.copyOf(categories);
    if (goals.size() != Math.max(0, fields.goals())
        || categories.size() != Math.max(0, fields.categories())) {
      throw new IllegalArgumentException("Incomplete ticket template.");
    }
    if (references(fields.description()) || references(fields.title())
        || goals.stream().anyMatch(TicketTemplate::references)) {
      throw new IllegalArgumentException("Remove attachment references from the template.");
    }
  }

  private static boolean references(String text) {
    return text != null && (!TicketAttachmentReferences.in(text).isEmpty()
        || text.contains("${attachment:"));
  }
}
