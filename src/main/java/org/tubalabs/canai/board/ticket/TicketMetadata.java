package org.tubalabs.canai.board.ticket;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.OffsetDateTime;
import java.util.Optional;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.integration.ai.EngineChoice;

/**
 * The core properties available without opening the description or any child entity.
 */
public record TicketMetadata(
    @NonNull TicketId id,
    long version,
    @NonNull String title,
    @NonNull TicketPriority priority,
    @NonNull TicketStatus status,
    @JsonProperty("substate") @NonNull Optional<TicketSubState> ticketSubState,
    @NonNull EngineChoice suggestedDesignEngine,
    @NonNull EngineChoice suggestedImplementationEngine,
    boolean ready,
    @NonNull OffsetDateTime created,
    @NonNull Optional<OffsetDateTime> completed,
    int responseVersion,
    String branchName) {

  public TicketMetadata {
    branchName = TicketBranchName.validate(id, branchName);
    TicketFields.core(title, version, responseVersion, status, ticketSubState,
        suggestedDesignEngine, suggestedImplementationEngine);
    if ((status == TicketStatus.DONE) != completed.isPresent()
        || (status == TicketStatus.TEST && responseVersion == 0)) {
      throw new IllegalArgumentException("Inconsistent ticket lifecycle metadata.");
    }
  }

  public TicketDbo withDescription(String text) {
    return new TicketDbo(id, version, title, text, priority, status, ticketSubState,
        suggestedDesignEngine, suggestedImplementationEngine, ready, created, completed,
        responseVersion, branchName);
  }
}
