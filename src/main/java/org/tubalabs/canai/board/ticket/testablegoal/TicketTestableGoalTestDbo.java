package org.tubalabs.canai.board.ticket.testablegoal;

import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record TicketTestableGoalTestDbo(
    @NonNull TicketId ticketId,
    @NonNull UUID goalId,
    int responseVersion,
    @NonNull String testedByUserId,
    @NonNull String comment,
    @NonNull TestResult result,
    @NonNull OffsetDateTime created,
    @NonNull String testedGoalText) {

  public TicketTestableGoalTestDbo {
    TicketFields.user(testedByUserId);
    if (responseVersion < 1) {
      throw new IllegalArgumentException("Testing iterations start at one.");
    }
  }

  public enum TestResult {
    PASSED,
    FAILED,
    NOT_TESTED,
    BLOCKED
  }
}
