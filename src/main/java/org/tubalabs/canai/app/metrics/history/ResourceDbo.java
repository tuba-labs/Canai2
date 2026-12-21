package org.tubalabs.canai.app.metrics.history;

import java.util.Optional;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Occupancy;
import org.tubalabs.canai.app.metrics.MachineUsage;
import org.tubalabs.canai.app.metrics.MetricSample;

record ResourceDbo(long first, long last, int saturated,
                   CounterDbo cores, CounterDbo cpuPercent, CounterDbo gb, CounterDbo ramPercent,
                   CounterDbo running, CounterDbo occupied, CounterDbo waiting) {
  static ResourceDbo of(MetricSample sample) {
    final MachineUsage machine = sample.machine();
    final Occupancy leases = sample.leases();
    final CounterDbo cpu = percent(machine.cores(), machine.processors());
    final boolean known = leases.capacity().isPresent();
    return new ResourceDbo(sample.timestamp(), sample.timestamp(), cpu.peak() >= 90 ? 1 : 0,
        counter(machine.cores()), cpu, counter(machine.usedGb()),
        percent(machine.usedGb(), machine.totalGb()), CounterDbo.of(sample.running()),
        known ? CounterDbo.of(leases.occupied()) : CounterDbo.MISSING,
        known ? CounterDbo.of(leases.waiting()) : CounterDbo.MISSING);
  }

  private static CounterDbo counter(Optional<Double> value) {
    return value.map(CounterDbo::of).orElse(CounterDbo.MISSING);
  }

  private static CounterDbo percent(Optional<Double> used, Optional<? extends Number> total) {
    return counter(total.filter(n -> n.doubleValue() > 0)
        .flatMap(n -> used.map(value -> value * 100 / n.doubleValue())));
  }

  ResourceDbo plus(ResourceDbo other) {
    return new ResourceDbo(Math.min(first, other.first), Math.max(last, other.last),
        saturated + other.saturated, cores.plus(other.cores), cpuPercent.plus(other.cpuPercent),
        gb.plus(other.gb), ramPercent.plus(other.ramPercent), running.plus(other.running),
        occupied.plus(other.occupied), waiting.plus(other.waiting));
  }
}
