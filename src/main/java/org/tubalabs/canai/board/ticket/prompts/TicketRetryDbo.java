package org.tubalabs.canai.board.ticket.prompts;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** A request to retry the failed operation at the saved workflow revision. */
public record TicketRetryDbo(
    @NonNull TicketId ticketId,
    @NonNull UUID id,
    long ticketVersion,
    @NonNull PromptType operation,
    @NonNull OffsetDateTime queuedAt,
    Optional<Integer> automaticMergeRetry) implements TicketChild {
  public TicketRetryDbo {
    automaticMergeRetry = automaticMergeRetry == null ? Optional.empty() : automaticMergeRetry;
  }
}
