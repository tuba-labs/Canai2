package org.tubalabs.canai.http.preparation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.http.preparation.PreparationBenchmarks.Row;
import org.tubalabs.canai.integration.ai.preparation.Preparation;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Mode;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;

class PreparationBenchmarksTest {
  @Test
  void separatesModesAndOperationsAndCountsOnlyMeasuredSamples() {
    final List<Preparation> samples = new ArrayList<>();
    for (int ms = 19; ms >= 0; ms--) {
      samples.add(new Preparation(Instant.EPOCH, "IMPLEMENTATION", Mode.FRESH,
          Map.of(Phase.INVOCATION, (long) ms)));
    }
    samples.add(new Preparation(Instant.EPOCH, "IMPLEMENTATION", Mode.FRESH,
        Map.of(Phase.FETCH, 0L)));
    samples.add(new Preparation(Instant.EPOCH, "IMPLEMENTATION_RESUME", Mode.RESUMED,
        Map.of(Phase.INVOCATION, 400L)));
    samples.add(new Preparation(Instant.EPOCH, "DESIGN", Mode.FRESH,
        Map.of(Phase.INVOCATION, 800L)));
    final List<PreparationBenchmarks> groups = PreparationBenchmarks.summarize(samples);
    assertThat(groups).hasSize(3);
    assertThat(groups.getFirst().rows()).contains(
        new Row("Total to harness invocation", 1, "800", "800"));
    assertThat(groups.get(1).rows()).contains(new Row("Git fetch", 1, "0", "0"),
        new Row("Total to harness invocation", 20, "9.5", "18"),
        new Row("Total to first model request", 0, "Unavailable", "Unavailable"));
    assertThat(groups.getLast().rows()).contains(
        new Row("Total to harness invocation", 1, "400", "400"));
    assertThat(PreparationBenchmarks.summarize(List.of())).isEmpty();
  }
}
