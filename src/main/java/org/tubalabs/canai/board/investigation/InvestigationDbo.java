package org.tubalabs.canai.board.investigation;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record InvestigationDbo(@NonNull UUID id, @NonNull String title, boolean archived,
                               boolean yolo,
                               @NonNull Instant created, @NonNull Instant modified,
                               Optional<UUID> endedInterview,
                               Optional<TicketId> sourceTicket, boolean privateTicket,
                               Optional<DreamSnapshot.Label> sourceDream,
                               Optional<CategoryDraft> sourceCategory) {
  public InvestigationDbo(UUID id, String title, boolean archived, Instant created,
      Instant modified) {
    this(id, title, archived, false, created, modified, Optional.empty(), Optional.empty(), false,
        Optional.empty(), Optional.empty());
  }

  public InvestigationDbo {
    TicketFields.title(title);
    sourceTicket = sourceTicket == null ? Optional.empty() : sourceTicket;
    if (privateTicket && sourceTicket.isEmpty() || yolo && sourceTicket.isPresent()) {
      throw new IllegalArgumentException("Invalid investigation ticket reference.");
    }
    sourceDream = sourceDream == null ? Optional.empty() : sourceDream;
    if (sourceDream.isPresent() && (yolo || sourceTicket.isPresent())) {
      throw new IllegalArgumentException("Invalid investigation dream reference.");
    }
    sourceCategory = sourceCategory == null ? Optional.empty() : sourceCategory;
    if (sourceCategory.isPresent()
        && (yolo || sourceTicket.isPresent() || sourceDream.isPresent())) {
      throw new IllegalArgumentException("Invalid investigation category reference.");
    }
    endedInterview = endedInterview == null ? Optional.empty() : endedInterview;
  }

  public boolean privateChat() {
    return yolo || privateTicket;
  }

  public static InvestigationDbo draft(UUID id) {
    final Instant now = Instant.now();
    return new InvestigationDbo(id, "New investigation", false, now, now);
  }
}
