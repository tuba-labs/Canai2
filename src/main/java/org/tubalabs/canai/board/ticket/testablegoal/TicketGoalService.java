package org.tubalabs.canai.board.ticket.testablegoal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;

public interface TicketGoalService {
  TicketTestableGoalDbo add(TicketId ticket, int sortingValue, String userId, String text);

  void addFirstTestGoal(TicketId ticket, int iteration, String userId, String text);

  TicketTestableGoalDbo edit(TicketId ticket, UUID goal, int sortingValue, String text);

  Optional<TicketTestableGoalDbo> find(TicketId ticket, UUID goal);

  List<TicketTestableGoalDbo> list(TicketId ticket, boolean includeArchived);

  /**
   * Retires a goal with response history, or removes one that has never been tested.
   */
  void delete(TicketId ticket, UUID goal);
}
