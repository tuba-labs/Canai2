package org.tubalabs.canai.board.ticket.testablegoal;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;

/**
 * Human acceptance records for an explicitly identified testing cycle.
 */
public interface TicketTestResponseService {
  default TicketTestableGoalTestDbo record(TicketId ticket, UUID goal, int responseVersion,
      String userId, TestResult result, String comment) {
    return record(ticket, goal, responseVersion, userId, result, comment, List.of());
  }

  TicketTestableGoalTestDbo record(TicketId ticket, UUID goal, int responseVersion,
      String userId, TestResult result, String comment, List<TicketAttachmentUpload> uploads);

  /** Pass unanswered active goals. Returns true only if there are goals and all now pass. */
  default boolean approveUnanswered(TicketId ticket, int responseVersion, String userId) {
    return approve(ticket, responseVersion, userId, Optional.empty());
  }

  /** Without a confirmation only unanswered goals can be passed. */
  boolean approve(TicketId ticket, int responseVersion, String userId,
      Optional<Confirmation> confirmation);

  record Confirmation(UUID revision, boolean replaceResults) {
  }

  Optional<TicketTestableGoalTestDbo> find(TicketId ticket, UUID goal, int responseVersion);

  List<TicketTestableGoalTestDbo> history(TicketId ticket, Collection<UUID> goals);

  List<TicketTestableGoalTestDbo> forIteration(TicketId ticket, Collection<UUID> goals,
      int responseVersion);

  void delete(TicketId ticket, UUID goal, int responseVersion);
}
