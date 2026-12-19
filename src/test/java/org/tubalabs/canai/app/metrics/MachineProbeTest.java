package org.tubalabs.canai.app.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.sun.management.OperatingSystemMXBean;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MachineProbeTest {
  private final OperatingSystemMXBean system = mock(OperatingSystemMXBean.class);
  private final MachineProbe probe = new MachineProbe(system);

  @Test
  void measuresMachineWideLoadInLogicalCoresAndUsedPhysicalMemory() {
    when(system.getAvailableProcessors()).thenReturn(8);
    when(system.getCpuLoad()).thenReturn(0.4);
    when(system.getTotalMemorySize()).thenReturn(32L << 30);
    when(system.getFreeMemorySize()).thenReturn(16L << 30);
    assertThat(probe.read()).isEqualTo(new MachineUsage(Optional.of(8), Optional.of(3.2),
        Optional.of(32.0), Optional.of(16.0)));
  }

  @Test
  void distinguishesUnavailableFromZeroAndKeepsIndependentCounters() {
    when(system.getAvailableProcessors()).thenReturn(8);
    when(system.getCpuLoad()).thenReturn(-1.0, Double.NaN, 0.0)
        .thenThrow(new UnsupportedOperationException());
    when(system.getTotalMemorySize()).thenReturn(0L, 1L, 1L, 1L << 30);
    when(system.getFreeMemorySize()).thenReturn(2L, -1L, 1L << 30);
    assertThat(probe.read().totalGb()).isEmpty();
    final MachineUsage invalid = probe.read();
    assertThat(invalid.cores()).isEmpty();
    assertThat(invalid.usedGb()).isEmpty();
    final MachineUsage idle = probe.read();
    assertThat(idle.cores()).contains(0.0);
    assertThat(idle.usedGb()).isEmpty();
    final MachineUsage unavailable = probe.read();
    assertThat(unavailable.cores()).isEmpty();
    assertThat(unavailable.usedGb()).contains(0.0);
  }

  @Test
  void keepsProcessorCapacityOnAStandardBeanWithoutExtendedMeasurements() {
    final java.lang.management.OperatingSystemMXBean basic =
        mock(java.lang.management.OperatingSystemMXBean.class);
    when(basic.getAvailableProcessors()).thenReturn(8);
    assertThat(new MachineProbe(basic).read()).isEqualTo(new MachineUsage(Optional.of(8),
        Optional.empty(), Optional.empty(), Optional.empty()));
  }
}
