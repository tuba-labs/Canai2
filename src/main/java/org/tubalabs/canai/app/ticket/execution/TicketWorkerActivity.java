package org.tubalabs.canai.app.ticket.execution;

import java.util.Set;
import org.tubalabs.canai.board.ticket.TicketId;

/** Live worker ownership, including work outside the agent invocation. */
public interface TicketWorkerActivity {
  Set<TicketId> activeTickets(String board);
}
