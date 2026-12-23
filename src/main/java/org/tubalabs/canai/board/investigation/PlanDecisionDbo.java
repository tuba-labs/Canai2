package org.tubalabs.canai.board.investigation;

import java.time.Instant;
import java.util.UUID;

public record PlanDecisionDbo(UUID exchange, UUID revision, UUID id, Instant at, String action,
                              String user, String feedback) {
}
