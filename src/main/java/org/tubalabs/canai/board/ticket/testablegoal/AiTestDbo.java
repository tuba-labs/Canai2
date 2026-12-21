package org.tubalabs.canai.board.ticket.testablegoal;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.work.ImplementationRevision;

@Builder(toBuilder = true)
public record AiTestDbo(TicketId ticketId, UUID id, UUID goalId, String testedGoalText,
                        ImplementationRevision implementation, OffsetDateTime created,
                        Verdict verdict, String comment, Optional<String> invalidatedAt)
    implements TicketChild {
  public enum Verdict {
    PASSED, FAILED, UNABLE_TO_TEST;

    public String label() {
      return switch (this) {
        case PASSED -> "Passed";
        case FAILED -> "Failed";
        case UNABLE_TO_TEST -> "Unable to test";
      };
    }
  }
}
