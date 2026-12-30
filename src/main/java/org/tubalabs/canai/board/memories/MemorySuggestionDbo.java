package org.tubalabs.canai.board.memories;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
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
    UUID entryId,
    boolean lesson,
    Optional<Evidence> evidence,
    Optional<UUID> splitFrom) {

  public record Evidence(String category, String quote, String source, String justification) {
  }

  public MemorySuggestionDbo(UUID id, long sequence, Optional<TicketId> ticket,
      MemoryProposal proposal, Optional<Publication> publication, Optional<Decision> decision,
      Optional<KnowledgeOrigin> origin, Optional<String> summary, UUID entryId, boolean lesson,
      Optional<Evidence> evidence) {
    this(id, sequence, ticket, proposal, publication, decision, origin, summary, entryId, lesson,
        evidence, Optional.empty());
  }

  public MemorySuggestionDbo(UUID id, long sequence, Optional<TicketId> ticket,
      MemoryProposal proposal, Optional<Publication> publication, Optional<Decision> decision,
      Optional<KnowledgeOrigin> origin, Optional<String> summary, UUID entryId) {
    this(id, sequence, ticket, proposal, publication, decision, origin, summary, entryId, false,
        Optional.empty());
  }

  public MemorySuggestionDbo(UUID id, long sequence, Optional<TicketId> ticket,
      MemoryProposal proposal, Optional<Publication> publication, Optional<Decision> decision) {
    this(id, sequence, ticket, proposal, publication, decision, Optional.empty(), Optional.empty(),
        MemoryDbo.entryId(proposal.filename()));
  }

  public MemorySuggestionDbo {
    splitFrom = splitFrom == null ? Optional.empty() : splitFrom;
    evidence = evidence == null ? Optional.empty() : evidence;
    if (entryId == null) {
      entryId = MemoryDbo.entryId(proposal.filename());
    }
    if (origin.isPresent() && ticket.filter(origin.orElseThrow().ticketId()::equals).isEmpty()) {
      throw new IllegalArgumentException("The review must belong to the originating ticket.");
    }
    final boolean asLesson = publication.filter(Publication::asLesson).isPresent();
    if (asLesson && (lesson || proposal instanceof EntryProposal entry
        && !(entry.change() instanceof KnowledgeChange.Write))) {
      throw new IllegalArgumentException("Only Product knowledge can be accepted as a Lesson.");
    }
    if (proposal instanceof EntryProposal entry) {
      if (entry.original().isPresent() && (!entry.original().get().id().equals(entryId)
          || entry.original().get().product() == lesson)
          || entry.chatExchange().isPresent() == ticket.isPresent()) {
        throw new IllegalArgumentException("Invalid review identity.");
      }
      if (publication.isPresent() && !asLesson) {
        final Publication saved = publication.orElseThrow();
        if (!entry.productReplacement() || !saved.result().entryId().equals(entryId)
            || !saved.revision().equals(entry.revision())
            || decision.filter(value -> value.outcome() == Outcome.ACCEPTED).isEmpty()) {
          throw new IllegalArgumentException("Invalid Product replacement result.");
        }
      }
    } else if (lesson && (!(proposal instanceof MemoryProposal.Create) || ticket.isPresent())) {
      throw new IllegalArgumentException("Expected a new Lesson from an investigation.");
    }
    if (sequence < 1) {
      throw new IllegalArgumentException("A suggestion needs an arrival sequence.");
    }
  }

  public boolean removal() {
    return proposal instanceof EntryProposal entry
        && entry.change() instanceof KnowledgeChange.Remove;
  }

  public boolean canAcceptAsLesson() {
    return pendingProductWrite();
  }

  boolean pendingProductWrite() {
    return !lesson && !removal() && decision.isEmpty() && publication.isEmpty();
  }

  public boolean asLesson() {
    return publication.filter(Publication::asLesson).isPresent();
  }

  boolean editableChatProduct(String revision) {
    return !lesson && publication.isEmpty() && proposal instanceof EntryProposal entry
        && entry.change() instanceof KnowledgeChange.Write && entry.revision().equals(revision);
  }

  public String displaySummary() {
    return summary.orElseGet(() -> MemoryFile.summary(proposal.content()));
  }

  public record Decision(@NonNull Outcome outcome, @NonNull Instant timestamp,
                         Optional<UUID> split, Optional<MemoryDbo> previous, boolean deleted) {
    public Decision(Outcome outcome, Instant timestamp) {
      this(outcome, timestamp, Optional.empty(), Optional.empty(), false);
    }

    public Decision {
      split = split == null ? Optional.empty() : split;
      previous = previous == null ? Optional.empty() : previous;
      if ((outcome == Outcome.SPLIT) != split.isPresent() || deleted && previous.isEmpty()) {
        throw new IllegalArgumentException("Incomplete Product knowledge decision.");
      }
    }

    public String label() {
      final String result = switch (outcome) {
        case ACCEPTED -> "Accepted";
        case REJECTED -> "Rejected";
        case SPLIT -> "Split into facts";
      };
      return previous.isEmpty() ? result
          : result + (deleted ? " · Existing knowledge deleted" : " · Existing knowledge kept");
    }
  }

  public enum Outcome {
    ACCEPTED, REJECTED, SPLIT
  }

  public record Publication(@NonNull String revision, @NonNull MemoryDbo result,
                            @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean asLesson) {
  }
}
