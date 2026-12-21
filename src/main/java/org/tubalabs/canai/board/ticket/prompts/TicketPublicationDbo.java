package org.tubalabs.canai.board.ticket.prompts;

import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;

/** A failed publication retry belongs to the original merge exchange, with its own evidence. */
@Builder(toBuilder = true)
public record TicketPublicationDbo(@NonNull TicketId ticketId, @NonNull UUID id,
                                   @NonNull UUID exchange, long ticketVersion,
                                   @NonNull TicketDiagnosticDbo diagnostic, @NonNull Kind kind,
                                   @NonNull String explanation,
                                   @NonNull Optional<TicketRetryDbo> retry)
    implements TicketChild {
  public TicketPublicationDbo {
    if (!ticketId.equals(diagnostic.ticketId()) || !id.equals(diagnostic.id())
        || retry.filter(item -> !ticketId.equals(item.ticketId()) || !id.equals(item.id()))
            .isPresent()) {
      throw new IllegalArgumentException("Publication evidence belongs to a different attempt.");
    }
  }

  public TicketWorkFailureDbo failure() {
    return new TicketWorkFailureDbo(ticketId, id, explanation, kind);
  }
}
