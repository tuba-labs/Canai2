package org.tubalabs.canai.board.ticket.advice;

import java.util.Optional;
import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketId;

/** One failed exchange, or one question in a specific interview round. */
public record AdviceSubject(@NonNull TicketId ticketId, @NonNull UUID reference,
                            @NonNull Optional<UUID> question) {
  public AdviceTopic topic() {
    return new AdviceTopic(ticketId, reference, question);
  }
}
