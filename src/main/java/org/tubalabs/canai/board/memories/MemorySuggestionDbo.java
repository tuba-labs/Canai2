package org.tubalabs.canai.board.memories;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record MemorySuggestionDbo(
    @NonNull UUID id,
    long sequence,
    @NonNull Optional<TicketId> ticket,
    @NonNull MemoryProposal proposal,
    @NonNull Optional<Publication> publication,
    @NonNull Optional<Decision> decision,
    @NonNull Optional<KnowledgeOrigin> origin,
    @NonNull Optional<String> summary,
    UUID entryId) {

  public MemorySuggestionDbo(UUID id, long sequence, Optional<TicketId> ticket,
      MemoryProposal proposal, Optional<Publication> publication, Optional<Decision> decision) {
    this(id, sequence, ticket, proposal, publication, decision, Optional.empty(), Optional.empty(),
        MemoryDbo.entryId(proposal.filename()));
  }

  public MemorySuggestionDbo {
    if (entryId == null) {
      entryId = MemoryDbo.entryId(proposal.filename());
    }
    if (origin.isPresent() && ticket.filter(origin.orElseThrow().ticketId()::equals).isEmpty()) {
      throw new IllegalArgumentException("The review must belong to the originating ticket.");
    }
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
