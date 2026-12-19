package org.tubalabs.canai.app.metrics;

import com.sun.management.OperatingSystemMXBean;
import java.lang.management.ManagementFactory;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class MachineProbe {
  private static final double GB = 1L << 30;
  private final java.lang.management.OperatingSystemMXBean system;

  MachineProbe() {
    this(ManagementFactory.getOperatingSystemMXBean());
  }

  MachineUsage read() {
    final Optional<Integer> processors = measure(system::getAvailableProcessors)
        .filter(count -> count > 0);
    if (!(system instanceof OperatingSystemMXBean machine)) {
      return new MachineUsage(processors, Optional.empty(), Optional.empty(), Optional.empty());
    }
    final Optional<Double> cores = measure(machine::getCpuLoad)
        .filter(load -> load >= 0 && load <= 1)
        .flatMap(load -> processors.map(count -> count * load));
    final Optional<Long> total = measure(machine::getTotalMemorySize).filter(bytes -> bytes > 0);
    final Optional<Double> used = total.flatMap(bytes -> measure(machine::getFreeMemorySize)
        .filter(free -> free >= 0 && free <= bytes).map(free -> (bytes - free) / GB));
    return new MachineUsage(processors, cores, total.map(bytes -> bytes / GB), used);
  }

  private static <T> Optional<T> measure(Supplier<T> read) {
    try {
      return Optional.of(read.get());
    } catch (final RuntimeException ignored) {
      // Each counter may be unavailable independently on this host.
      return Optional.empty();
    }
  }
}
