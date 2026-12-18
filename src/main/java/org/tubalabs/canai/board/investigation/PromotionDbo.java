package org.tubalabs.canai.board.investigation;

import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record PromotionDbo(@NonNull UUID turnId, @NonNull UUID id, int number,
                           @NonNull TicketId ticketId, boolean published) {
}
