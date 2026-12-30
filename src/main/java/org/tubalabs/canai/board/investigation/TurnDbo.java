package org.tubalabs.canai.board.investigation;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.input.InterviewResults;
import org.tubalabs.canai.integration.ai.EngineChoice;

/** One user operation. Retries belong to this same turn. */
@Builder(toBuilder = true)
public record TurnDbo(@NonNull UUID investigationId, @NonNull UUID id, int sequence,
                      @NonNull Kind kind, @NonNull Instant created,
                      Optional<EngineChoice> initialEngine, Optional<InterviewStep> interview,
                      Optional<TicketOrder> order, Optional<InterviewResults> results,
                      Optional<UUID> sourceProposal) {
  public TurnDbo(UUID investigationId, UUID id, int sequence, Kind kind, Instant created,
      Optional<EngineChoice> initialEngine, Optional<InterviewStep> interview,
      Optional<TicketOrder> order) {
    this(investigationId, id, sequence, kind, created, initialEngine, interview, order,
        Optional.empty(), Optional.empty());
  }

  public TurnDbo(UUID investigationId, UUID id, int sequence, Kind kind, Instant created,
      Optional<EngineChoice> initialEngine, Optional<InterviewStep> interview) {
    this(investigationId, id, sequence, kind, created, initialEngine, interview, Optional.empty());
  }

  public TurnDbo(UUID investigationId, UUID id, int sequence, Kind kind, Instant created,
      Optional<EngineChoice> initialEngine) {
    this(investigationId, id, sequence, kind, created, initialEngine, Optional.empty());
  }

  public TurnDbo {
    sourceProposal = sourceProposal == null ? Optional.empty() : sourceProposal;
    results = results == null ? Optional.empty() : results;
    order = order == null ? Optional.empty() : order;
    interview = interview == null ? Optional.empty() : interview;
  }

  public boolean automatic() {
    return (kind.drafting() || kind == Kind.CHAT && interview.isEmpty())
        && order.filter(TicketOrder::automatic).isPresent();
  }

  public BoardSettingsDbo defaults(BoardSettingsDbo fallback) {
    return order.map(value -> value.apply(fallback)).orElse(fallback);
  }

  public enum Kind {
    CHAT, SINGLE, SEQUENTIAL, BREAKDOWN, COMPACT, PLAN, EXECUTE, REJECT;

    public boolean singleTicket() {
      return this == SINGLE || this == SEQUENTIAL;
    }

    public boolean drafting() {
      return singleTicket() || this == BREAKDOWN;
    }

    public boolean yolo() {
      return this == PLAN || this == EXECUTE || this == REJECT;
    }

    boolean answer() {
      return this == CHAT || this == PLAN || this == EXECUTE;
    }
  }
}
