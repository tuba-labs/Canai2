package org.tubalabs.canai.board.ticket;

import java.time.YearMonth;
import java.util.List;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;

public interface TicketHistoryService {
  List<YearMonth> archiveMonths();

  List<TicketMetadata> listArchived(YearMonth completionMonth);

  List<TicketTransitionDbo> transitions(TicketId ticket);
}
