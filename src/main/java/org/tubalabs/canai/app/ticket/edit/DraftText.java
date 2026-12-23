package org.tubalabs.canai.app.ticket.edit;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.investigation.DraftRequirements;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;

/** Only these fields can cross the edit boundary. Numbers identify drafts within the order. */
public record DraftText(int number, String title, String text, List<String> goals) {
  public DraftText {
    goals = List.copyOf(goals);
  }

  DraftText checked(DraftText original, DraftRequirements required, boolean automatic,
      Set<Integer> fixedTitles) {
    final String heading = required.fill(title);
    TicketFields.title(heading);
    final List<String> merged = required.goals(goals);
    if (number != original.number || fixedTitles.contains(number) && !heading.equals(original.title)
        || text.isBlank() || automatic && merged.isEmpty()
        || merged.size() > original.goals.size() || goals.stream().anyMatch(String::isBlank)
        || goals.stream().distinct().count() != goals.size()
        || !references().equals(original.references())) {
      throw new IllegalArgumentException("Invalid draft edit.");
    }
    return new DraftText(number, heading, required.text(heading, required.fill(text)), merged);
  }

  private Set<UUID> references() {
    final String content = title + "\n" + text + "\n" + String.join("\n", goals);
    if (TicketAttachmentReferences.malformed(content)) {
      throw new IllegalArgumentException("Malformed attachment reference.");
    }
    return TicketAttachmentReferences.in(content);
  }
}
