package org.tubalabs.canai.board.ticket.history;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

/** Shares the identifier of the Manual test arrival, even if the ticket has since moved. */
@Builder(toBuilder = true)
public record ManualHookDbo(@NonNull TicketId ticketId, @NonNull UUID id,
                            @NonNull Optional<OffsetDateTime> started,
                            @NonNull Optional<OffsetDateTime> finished,
                            @NonNull Outcome outcome) implements TicketChild {
  public enum Outcome {
    STARTED, SUCCEEDED, FAILED, SKIPPED
  }
}
