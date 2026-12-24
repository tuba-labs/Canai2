package org.tubalabs.canai.board.ticket.subtask;

import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

public record SubtaskAttemptDbo(TicketId ticketId, UUID id, int item, long sequence,
                                String outcome, String evidence, String commit)
    implements TicketChild {
  public static final String NO_CHANGE = "No change required";

  public boolean completed() {
    return !commit.isEmpty() || NO_CHANGE.equals(outcome);
  }
}
