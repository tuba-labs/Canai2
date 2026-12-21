package org.tubalabs.canai.board.ticket.recovery;

import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record TicketRecoveryDbo(@NonNull TicketId ticketId, @NonNull UUID id,
                                @NonNull RecoveryRequest request, @NonNull TicketId recovery)
    implements TicketChild {
  public TicketRecoveryDbo {
    if (request.original().equals(recovery)
        || !ticketId.equals(request.original()) && !ticketId.equals(recovery)) {
      throw new IllegalArgumentException("Inconsistent recovery link.");
    }
  }
}
