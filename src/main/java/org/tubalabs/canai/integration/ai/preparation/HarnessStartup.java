package org.tubalabs.canai.integration.ai.preparation;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;

/** UTC anchors cross JVM and OTLP boundaries only. Launch duration uses the harness JVM clock. */
public record HarnessStartup(Instant invoked, long launchMs, Optional<Instant> firstRequest) {
  public Preparation apply(Preparation base) {
    final Map<Phase, Long> times = new EnumMap<>(Phase.class);
    times.putAll(base.milliseconds());
    final long elapsed = Duration.between(base.started(), invoked).toMillis();
    if (elapsed >= 0) {
      times.putIfAbsent(Phase.INVOCATION, elapsed);
      times.putIfAbsent(Phase.FIRST_INVOCATION, times.get(Phase.INVOCATION));
    }
    times.put(Phase.LAUNCH, launchMs);
    firstRequest.ifPresent(request -> {
      final long startup = request.toEpochMilli() - invoked.toEpochMilli();
      if (startup >= 0 && times.containsKey(Phase.INVOCATION)) {
        times.put(Phase.STARTUP, startup);
        times.put(Phase.MODEL_REQUEST, times.get(Phase.INVOCATION) + startup);
      }
    });
    return base.toBuilder().milliseconds(times).build();
  }
}
