package org.tubalabs.canai.board.ticket.advice;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.TokenUsage;

@Builder(toBuilder = true)
public record BlockerMessageDbo(
    @NonNull TicketId ticketId, @NonNull UUID id, @NonNull UUID reference,
    @NonNull Optional<UUID> question, long sequence, @NonNull OffsetDateTime started,
    @NonNull String message, @NonNull EngineChoice engine, @NonNull String prompt,
    @NonNull Optional<String> answer, @NonNull Optional<String> error,
    @NonNull Optional<UUID> thread, @NonNull Optional<TokenUsage> usage) implements TicketChild {

  public AdviceSubject subject() {
    return new AdviceSubject(ticketId, reference, question);
  }

  public boolean pending() {
    return answer.isEmpty() && error.isEmpty();
  }
}
