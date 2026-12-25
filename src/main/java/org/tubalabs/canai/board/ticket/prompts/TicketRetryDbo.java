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
    Optional<Integer> automaticMergeRetry,
    Optional<Integer> automaticTestingRetry,
    Optional<String> guidance) implements TicketChild {
  public TicketRetryDbo {
    guidance = guidance == null ? Optional.empty() : guidance;
    automaticMergeRetry = automaticMergeRetry == null ? Optional.empty() : automaticMergeRetry;
    automaticTestingRetry = automaticTestingRetry == null
        ? Optional.empty() : automaticTestingRetry;
  }

  public TicketRetryDbo(TicketId ticketId, UUID id, long ticketVersion, PromptType operation,
      OffsetDateTime queuedAt, Optional<Integer> automaticRetry) {
    this(ticketId, id, ticketVersion, operation, queuedAt,
        operation.integratesTesting() ? Optional.empty() : automaticRetry,
        operation.integratesTesting() ? automaticRetry : Optional.empty(), Optional.empty());
  }

  public boolean automatic() {
    return automaticTestingRetry.isPresent() || automaticMergeRetry.isPresent();
  }
}
