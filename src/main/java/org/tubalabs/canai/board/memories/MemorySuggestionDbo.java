package org.tubalabs.canai.board.memories;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record MemorySuggestionDbo(
    @NonNull UUID id,
    long sequence,
    @NonNull Optional<TicketId> ticket,
    @NonNull MemoryProposal proposal,
    @NonNull Optional<Publication> publication,
    @NonNull Optional<Decision> decision) {

  public MemorySuggestionDbo {
    if (sequence < 1) {
      throw new IllegalArgumentException("A memory suggestion needs an arrival sequence.");
    }
  }

  public record Decision(@NonNull Outcome outcome, @NonNull Instant timestamp) {
  }

  public enum Outcome {
    ACCEPTED, REJECTED
  }

  public record Publication(@NonNull String revision, @NonNull MemoryDbo result) {
  }
}
