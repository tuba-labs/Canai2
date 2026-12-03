package org.tubalabs.canai.board.ticket.input;

import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record TicketInputQuestionDbo(
    @NonNull TicketId ticketId,
    @NonNull UUID roundId,
    @NonNull UUID id,
    int position,
    @NonNull String question,
    @NonNull Optional<String> answer) implements TicketChild {
  public TicketInputQuestionDbo {
    if (position < 1 || question.isBlank()) {
      throw new IllegalArgumentException("An interview question needs a position and text.");
    }
    if (answer.filter(String::isBlank).isPresent()) {
      throw new IllegalArgumentException("An interview answer must contain text.");
    }
  }
}
