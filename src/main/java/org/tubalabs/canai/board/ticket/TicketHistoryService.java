package org.tubalabs.canai.board.ticket;

import java.time.YearMonth;
import java.util.List;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;

public interface TicketHistoryService {
  /** Full IDs across all locations, in canonical order. Recheck each under its ticket lock. */
  List<TicketId> allIds();

  List<YearMonth> archiveMonths();

  List<TicketMetadata> listArchived(YearMonth completionMonth);

  List<TicketTransitionDbo> transitions(TicketId ticket);
}
