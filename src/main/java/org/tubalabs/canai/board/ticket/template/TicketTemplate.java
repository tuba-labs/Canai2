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
    checkReferences("title", fields.title());
    checkReferences("description", fields.description());
    for (int index = 0; index < goals.size(); index++) {
      checkReferences("goals-" + index, goals.get(index));
    }
  }

  private static void checkReferences(String field, String text) {
    if (text != null && (!TicketAttachmentReferences.in(text).isEmpty()
        || text.contains("${attachment:"))) {
      throw new InvalidTemplateField(field, "Remove attachment references from the template.");
    }
  }
}
