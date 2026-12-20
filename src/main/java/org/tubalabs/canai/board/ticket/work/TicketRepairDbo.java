package org.tubalabs.canai.board.ticket.work;

import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

/** One explicit request. Its UUID also identifies the single permitted prompt exchange. */
@Builder(toBuilder = true)
public record TicketRepairDbo(@NonNull TicketId ticketId, @NonNull UUID id, long ticketVersion,
                              @NonNull UUID blocker, @NonNull Operation operation,
                              @NonNull OffsetDateTime requested, @NonNull State state,
                              @NonNull String result) implements TicketChild {
  public enum Operation {
    CHECKOUT, EXECUTION, MERGE, BUILD
  }

  public enum State {
    QUEUED, RUNNING, VERIFIED, FAILED
  }

  public boolean pending() {
    return state == State.QUEUED || state == State.RUNNING;
  }
}
