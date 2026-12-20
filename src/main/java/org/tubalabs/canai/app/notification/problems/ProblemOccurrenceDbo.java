package org.tubalabs.canai.app.notification.problems;

import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.app.notification.OperationalAlert;
import org.tubalabs.canai.app.notification.problems.BoardIssue.Area;

@Builder(toBuilder = true)
record ProblemOccurrenceDbo(UUID watch, UUID fingerprint, Area area,
                            Optional<OperationalAlert> pending) {
}
