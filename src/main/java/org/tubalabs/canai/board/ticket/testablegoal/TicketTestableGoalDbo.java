package org.tubalabs.canai.board.ticket.testablegoal;

import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record TicketTestableGoalDbo(
    @NonNull TicketId ticketId,
    @NonNull UUID id,
    int sortingValue,
    @NonNull String createdByUserId,
    @NonNull String text,
    @NonNull OffsetDateTime created,
    boolean archived) implements TicketChild {

  public TicketTestableGoalDbo {
    TicketFields.user(createdByUserId);
  }
}
