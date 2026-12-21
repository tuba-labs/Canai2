package org.tubalabs.canai.board.ticket.history;

import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.preparation.Preparation;

/** Keyed by exchange, or by worker claim for a failure before creating an exchange. */
@Builder(toBuilder = true)
public record TicketPreparationDbo(@NonNull TicketId ticketId, @NonNull UUID id,
                                   @NonNull Preparation timing) implements TicketChild {
}
