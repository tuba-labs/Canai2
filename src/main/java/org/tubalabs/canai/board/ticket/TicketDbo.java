package org.tubalabs.canai.board.ticket;

import java.time.OffsetDateTime;
import java.util.Optional;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.integration.ai.EngineChoice;

@Builder(toBuilder = true)
public record TicketDbo(
    @NonNull TicketId id,
    long version,
    @NonNull String title,
    @NonNull String text,
    @NonNull TicketPriority priority,
    @NonNull TicketStatus status,
    @NonNull Optional<TicketSubState> ticketSubState,
    @NonNull EngineChoice suggestedDesignEngine,
    @NonNull EngineChoice suggestedImplementationEngine,
    boolean ready,
    @NonNull OffsetDateTime created,
    @NonNull Optional<OffsetDateTime> completed,
    int responseVersion,
    String branchName) {

  public TicketDbo {
    branchName = TicketBranchName.validate(id, branchName);
    TicketFields.core(title, version, responseVersion, status, ticketSubState,
        suggestedDesignEngine, suggestedImplementationEngine);
  }

  public TicketMetadata metadata() {
    return new TicketMetadata(id, version, title, priority, status, ticketSubState,
        suggestedDesignEngine, suggestedImplementationEngine, ready, created, completed,
        responseVersion, branchName);
  }
}
