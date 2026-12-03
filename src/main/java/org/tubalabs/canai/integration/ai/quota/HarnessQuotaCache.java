package org.tubalabs.canai.integration.ai.quota;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.Harness;

/** Shares a quota check across requests for the same harness, including failed checks. */
@Component
@Slf4j
public final class HarnessQuotaCache {
  private static final Duration REFRESH = Duration.ofMinutes(1);
  private final Map<String, Sample> samples = new ConcurrentHashMap<>();
  private final Clock clock;

  public HarnessQuotaCache() {
    this(Clock.systemUTC());
  }

  HarnessQuotaCache(Clock clock) {
    this.clock = clock;
  }

  public List<HarnessQuota> remaining(Harness harness) {
    return samples.compute(harness.id(), (id, sample) -> {
      if (sample != null && clock.instant().isBefore(sample.expires())) {
        return sample;
      }
      final List<HarnessQuota> quotas = read(harness);
      return new Sample(quotas, clock.instant().plus(REFRESH));
    }).quotas();
  }

  private static List<HarnessQuota> read(Harness harness) {
    try {
      return List.copyOf(harness.remainingQuota());
    } catch (final AgentException e) {
      log.debug("Quota unavailable for {}", harness.id(), e);
      return List.of();
    }
  }

  private record Sample(List<HarnessQuota> quotas, Instant expires) {
  }
}
