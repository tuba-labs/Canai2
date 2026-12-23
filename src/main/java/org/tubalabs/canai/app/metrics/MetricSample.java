package org.tubalabs.canai.app.metrics;

import org.tubalabs.canai.app.ai.ResourceLeaseManager.Occupancy;

public record MetricSample(
    long timestamp, MachineUsage machine, int running, Occupancy leases) {
}
