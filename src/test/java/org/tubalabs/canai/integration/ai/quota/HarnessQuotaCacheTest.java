package org.tubalabs.canai.integration.ai.quota;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.Harness;

class HarnessQuotaCacheTest {
  @Test
  void sharesReadsPerHarnessAndReplacesExpiredNumbersOnFailure() {
    final Clock clock = mock(Clock.class);
    final Instant start = Instant.EPOCH;
    when(clock.instant()).thenReturn(start);
    final HarnessQuotaCache cache = new HarnessQuotaCache(clock);
    final Harness first = mock(Harness.class);
    final Harness second = mock(Harness.class);
    when(first.id()).thenReturn("first");
    when(second.id()).thenReturn("second");
    final HarnessQuota.Tokens tokens = new HarnessQuota.Tokens("", 1234);
    when(first.remainingQuota()).thenReturn(List.of(tokens)).thenThrow(new AgentException("Down"))
        .thenReturn(List.of(tokens));
    assertThat(cache.remaining(first)).containsExactly(tokens);
    assertThat(cache.remaining(first)).containsExactly(tokens);
    assertThat(cache.remaining(second)).isEmpty();
    verify(first).remainingQuota();
    when(clock.instant()).thenReturn(start.plusSeconds(60));
    assertThat(cache.remaining(first)).isEmpty();
    assertThat(cache.remaining(first)).isEmpty();
    verify(first, times(2)).remainingQuota();
    when(clock.instant()).thenReturn(start.plusSeconds(120));
    assertThat(cache.remaining(first)).containsExactly(tokens);
  }
}
