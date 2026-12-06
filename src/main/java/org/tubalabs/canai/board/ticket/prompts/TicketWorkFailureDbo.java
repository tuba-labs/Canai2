package org.tubalabs.canai.board.ticket.prompts;

import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

/** A valid reply that reported a failure or whose repository changes could not be verified. */
public record TicketWorkFailureDbo(@NonNull TicketId ticketId, @NonNull UUID id,
                                   @NonNull String explanation) implements TicketChild {
}
