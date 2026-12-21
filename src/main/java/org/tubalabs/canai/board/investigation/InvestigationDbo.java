package org.tubalabs.canai.board.investigation;

import java.time.Instant;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketFields;

@Builder(toBuilder = true)
public record InvestigationDbo(@NonNull UUID id, @NonNull String title, boolean archived,
                               boolean yolo,
                               @NonNull Instant created, @NonNull Instant modified) {
  public InvestigationDbo(UUID id, String title, boolean archived, Instant created,
      Instant modified) {
    this(id, title, archived, false, created, modified);
  }

  public InvestigationDbo {
    TicketFields.title(title);
  }

  public static InvestigationDbo draft(UUID id) {
    final Instant now = Instant.now();
    return new InvestigationDbo(id, "New investigation", false, now, now);
  }
}
