package org.tubalabs.canai.app.metrics.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tubalabs.canai.app.metrics.history.ResourceHistoryTest.sample;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ResourceStoreTest {
  @TempDir
  Path directory;

  @Test
  void measuresFullFilesAndWrapsAcrossSeveralYearsWithoutGrowing() throws IOException {
    long total = 0;
    for (final Resolution resolution : Resolution.values()) {
      final Path file = directory.resolve(resolution.name());
      final long cycle = resolution.slots * resolution.millis;
      final long origin = cycle * 100;
      try (final BufferedOutputStream out = new BufferedOutputStream(Files.newOutputStream(file))) {
        for (int i = 0; i < resolution.slots; i++) {
          final long time = origin + i * resolution.millis;
          final ResourceDbo first = ResourceDbo.of(sample(time, 2.0, 8.0, 2));
          final ResourceDbo last = ResourceDbo.of(sample(time + 5000, 9.0, 12.0, 3));
          out.write(ResourceCodec.encode(first.plus(last)));
        }
      }
      final long size = Files.size(file);
      total += size;
      final ResourceStore store = new ResourceStore(file, resolution);
      for (int i = 1; i <= 36; i++) {
        final long now = origin + cycle * i;
        store.append(ResourceDbo.of(sample(now, 4.0, 10.0, 1)));
        final List<ResourceDbo> rows = new ArrayList<>();
        store.visit(now - resolution.millis, now + 1, now, rows::add);
        assertThat(rows).hasSize(i == 1 ? 2 : 1);
        assertThat(rows.getLast().cores()).isEqualTo(CounterDbo.of(4));
        assertThat(Files.size(file)).isEqualTo(size);
      }
    }
    assertThat(total).isEqualTo(8_525_704);
  }

  @Test
  void ignoresTornSlotsAndPreservesAdjacentMinutes() throws IOException {
    final Path file = directory.resolve("minutes");
    final ResourceStore store = new ResourceStore(file, Resolution.MINUTE);
    store.append(ResourceDbo.of(sample(5000, 2.0, 10.0, 1)));
    store.append(ResourceDbo.of(sample(60_000, 4.0, 12.0, 2)));
    final byte[] data = Files.readAllBytes(file);
    data[40] ^= 1;
    Files.write(file, data);
    final List<ResourceDbo> rows = new ArrayList<>();
    store.visit(0, 120_000, 120_000, rows::add);
    assertThat(rows).extracting(ResourceDbo::first).containsExactly(60_000L);
  }
}
