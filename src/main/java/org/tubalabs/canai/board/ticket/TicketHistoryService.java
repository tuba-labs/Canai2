package org.tubalabs.canai.board.ticket;

import java.time.YearMonth;
import java.util.List;

public interface TicketHistoryService {
  List<YearMonth> archiveMonths();

  List<TicketMetadata> listArchived(YearMonth completionMonth);
}
