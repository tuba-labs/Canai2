package org.tubalabs.canai.integration.ai.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer.Span;

class PreparationTimerTest {
  @Test
  void preservesBothPickupOffsetsWithoutChargingResponseTimeToStartup() {
    final AtomicLong ms = new AtomicLong(100);
    final PreparationTimer main = new PreparationTimer(() -> ms.get() * 1000000, Instant.EPOCH);
    final Harness harness = mock(Harness.class);
    final HarnessRequest request = new HarnessRequest(new EngineChoice("fake", null, null),
        "example", Path.of("."), Path.of("attempt"));
    when(harness.start(request)).thenAnswer(call -> {
      ms.addAndGet(12);
      return mock(HarnessRun.class);
    });
    ms.addAndGet(5);
    main.scheduled();
    try (final Span ignored = main.measure(Phase.FETCH)) {
      ms.addAndGet(95);
    }
    final PreparationTimer first = main.classification();
    first.launch(harness, request);
    main.classified(first);
    ms.addAndGet(138);
    main.launch(harness, request);
    ms.addAndGet(9000);
    final Instant invoked = main.startup(Optional.empty()).orElseThrow().invoked();
    assertThat(main.snapshot("IMPLEMENTATION", Optional.of(invoked.plusMillis(55))).milliseconds())
        .containsEntry(Phase.SCHEDULING, 5L).containsEntry(Phase.FETCH, 95L)
        .containsEntry(Phase.FIRST_INVOCATION, 100L).containsEntry(Phase.INVOCATION, 250L)
        .containsEntry(Phase.LAUNCH, 12L).containsEntry(Phase.STARTUP, 55L)
        .containsEntry(Phase.MODEL_REQUEST, 305L);
    assertThat(first.snapshot("TICKET_CLASSIFICATION", Optional.empty()).milliseconds())
        .containsEntry(Phase.INVOCATION, 100L).doesNotContainKeys(Phase.MODEL_REQUEST,
            Phase.STARTUP);
  }
}
