package org.tubalabs.canai.app.ticket.edit;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.investigation.DraftRequirements;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;

/** Only these fields can cross the edit boundary. Numbers identify drafts within the order. */
public record DraftText(int number, String title, String text, List<String> goals,
                        @JsonIgnore Map<String, String> templateValues) {
  public DraftText(int number, String title, String text, List<String> goals) {
    this(number, title, text, goals, Map.of());
  }

  public DraftText {
    templateValues = templateValues == null ? Map.of() : Map.copyOf(templateValues);
    goals = List.copyOf(goals);
  }

  DraftText checked(DraftText original, TicketTemplate template, boolean automatic,
      Set<Integer> fixedTitles) {
    final DraftRequirements required = new DraftRequirements(template, original.templateValues);
    final String heading = required.title(title);
    TicketFields.title(heading);
    final List<String> merged = required.goals(goals);
    if (number != original.number || fixedTitles.contains(number) && !heading.equals(original.title)
        || text.isBlank() || automatic && merged.isEmpty()
        || merged.size() > original.goals.size() || goals.stream().anyMatch(String::isBlank)
        || goals.stream().distinct().count() != goals.size()
        || !references().equals(original.references())) {
      throw new IllegalArgumentException("Invalid draft edit.");
    }
    return new DraftText(number, heading, required.text(heading, text), merged,
        original.templateValues);
  }

  private Set<UUID> references() {
    final String content = title + "\n" + text + "\n" + String.join("\n", goals);
    if (TicketAttachmentReferences.malformed(content)) {
      throw new IllegalArgumentException("Malformed attachment reference.");
    }
    return TicketAttachmentReferences.in(content);
  }
}
