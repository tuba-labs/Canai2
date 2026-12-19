package org.tubalabs.canai.app.metrics;

import java.util.Optional;

public record MachineUsage(
    Optional<Integer> processors, Optional<Double> cores,
    Optional<Double> totalGb, Optional<Double> usedGb) {
}
