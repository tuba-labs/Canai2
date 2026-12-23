package org.tubalabs.canai.board.investigation;

import java.time.Instant;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.ticket.BacklogChange;
import org.tubalabs.canai.board.ticket.PlanReceiptDbo;

@Builder(toBuilder = true)
public record PlanOperationDbo(UUID plan, UUID id, Instant started, BacklogChange change,
                               long version, Outcome outcome, String detail) {
  public enum Outcome {
    PENDING, COMPLETED, SKIPPED, FAILED
  }

  PlanReceiptDbo receipt() {
    return new PlanReceiptDbo(change.ticket(), id, plan, version);
  }
}
