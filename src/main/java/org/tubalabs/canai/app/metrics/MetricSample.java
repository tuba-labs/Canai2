package org.tubalabs.canai.app.metrics;

import java.util.Optional;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Occupancy;
import org.tubalabs.canai.integration.ai.TokenUsage;

public record MetricSample(
    long timestamp, MachineUsage machine, Optional<TokenUsage> tokens,
    int running, Occupancy leases) {
}
