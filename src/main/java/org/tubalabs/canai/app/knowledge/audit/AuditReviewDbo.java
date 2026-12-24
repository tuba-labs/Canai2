package org.tubalabs.canai.app.knowledge.audit;

import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.knowledge.audit.AuditDecision;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding.Action;

@Builder(toBuilder = true)
public record AuditReviewDbo(UUID report, AuditFinding finding, String excerpt,
                             Optional<Action> decision, Optional<UUID> destination) {
  AuditReviewDbo decided(AuditDecision choice) {
    return toBuilder().decision(Optional.of(choice.action())).destination(choice.target()).build();
  }
}
