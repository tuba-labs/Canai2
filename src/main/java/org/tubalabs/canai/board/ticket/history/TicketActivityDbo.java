package org.tubalabs.canai.board.ticket.history;

import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval;

public record TicketActivityDbo(@NonNull TicketId ticketId, @NonNull UUID id, int iteration,
                                @NonNull WorkStage stage, @NonNull UUID exchange,
                                @NonNull ActivityInterval interval) implements TicketChild {
  public TicketActivityDbo {
    if (iteration < 1) {
      throw new IllegalArgumentException("Expected a positive testing iteration.");
    }
  }
}
