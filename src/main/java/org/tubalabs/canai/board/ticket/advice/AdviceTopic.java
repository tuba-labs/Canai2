package org.tubalabs.canai.board.ticket.advice;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketId;

/** A question within its round, or the exact failed exchange (including cleanup). */
public record AdviceTopic(@NonNull TicketId ticket, @NonNull UUID reference,
                          @NonNull Optional<UUID> question) {
  public UUID conversation(String board) {
    final String key = board + "/" + ticket + "/" + reference + "/"
        + question.map(UUID::toString).orElse("failure");
    return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
  }
}
