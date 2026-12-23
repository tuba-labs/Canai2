package org.tubalabs.canai.app.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.tubalabs.canai.app.agent.AgentClient;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Occupancy;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ResourceLimitChanged;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.integration.ai.McpConnection.ResourceWait;

@Timeout(10)
class ResourceLeaseManagerTest {
  private static final Instant NOW = Instant.parse("2026-12-19T10:00:00Z");
  private static final Duration TIMEOUT = Duration.ofHours(1);
  private static final Instant EXPIRES = NOW.plusSeconds(7200);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final Clock clock = mock(Clock.class);
  private final ResourceLeaseManager leases = new ResourceLeaseManager(settings, clock);
  private final UUID first = UUID.randomUUID();
  private final UUID second = UUID.randomUUID();
  private final UUID third = UUID.randomUUID();

  @BeforeEach
  void setUp() throws IOException {
    when(clock.instant()).thenReturn(NOW);
    when(settings.loadScheduling()).thenReturn(BoardSettingsDbo.builder()
        .writeParallelism(Optional.of(3)).maxResourceLeases(Optional.of(1)).build());
  }

  @Test
  void locallyHostedImplementationCanReleaseAndReacquireOnTheService() throws Exception {
    final AgentClient client = mock(AgentClient.class);
    when(client.resources(eq("acquire"), anyString())).thenReturn(second.toString(),
        third.toString());
    final ResourceLeaseManager local = new ResourceLeaseManager(settings, Optional.of(client));
    try (final Run run = local.open("board", first, TIMEOUT, Instant.now().plus(TIMEOUT))) {
      assertThat(run.acquire()).contains(second);
      assertThat(run.release(third)).isFalse();
      assertThat(run.release(second)).isTrue();
      assertThat(run.release(second)).isTrue();
      verify(client).resources("close", first.toString());
      assertThat(run.acquire()).contains(third);
      assertThat(run.release(second)).isFalse();
      assertThat(run.release(third)).isTrue();
    }
  }

  @Test
  void displaysTheIdleLimitWithoutChangingTheFirstAdmission() throws Exception {
    assertThat(leases.occupancy()).isEqualTo(new Occupancy(0, Optional.of(1), 0));
    when(settings.loadScheduling()).thenReturn(BoardSettingsDbo.builder()
        .maxResourceLeases(Optional.of(2)).build());
    try (final Run a = open("a", first); final Run b = open("b", second)) {
      assertThat(a.acquire()).isPresent();
      assertThat(b.acquire()).isPresent();
      assertThat(leases.occupancy()).isEqualTo(new Occupancy(2, Optional.of(2), 0));
    }
    assertThat(leases.occupancy()).isEqualTo(new Occupancy(0, Optional.of(2), 0));
  }

  @Test
  void threeWorkersShareOneFifoAndRetriesJoinTheSameGrant() throws Exception {
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
         final Run a = open("a", first);
         final Run b = open("b", second);
         final Run c = open("a", third)) {
      final UUID held = a.acquire().orElseThrow();
      assertThat(a.acquire()).contains(held);
      final CountDownLatch developed = new CountDownLatch(2);
      final CountDownLatch requestLast = new CountDownLatch(1);
      final Future<Optional<UUID>> interrupted = workers.submit(() -> {
        developed.countDown();
        return b.acquire();
      });
      final Future<Optional<UUID>> last = workers.submit(() -> {
        developed.countDown();
        requestLast.await(2, TimeUnit.SECONDS);
        return c.acquire();
      });
      assertThat(developed.await(2, TimeUnit.SECONDS)).isTrue();
      queued("b", second, 1);
      requestLast.countDown();
      queued("a", third, 2);
      assertThat(leases.occupancy()).isEqualTo(new Occupancy(1, Optional.of(1), 2));
      assertThat(interrupted.cancel(true)).isTrue();
      final Future<Optional<UUID>> retry = workers.submit(b::acquire);
      final Future<Optional<UUID>> duplicate = workers.submit(b::acquire);
      assertThat(leases.positions("b")).containsOnlyKeys(second).containsEntry(second, 1);
      assertThat(b.release(held)).isFalse();
      assertThat(retry.isDone()).isFalse();
      assertThat(a.release(held)).isTrue();
      final UUID next = retry.get(2, TimeUnit.SECONDS).orElseThrow();
      assertThat(duplicate.get(2, TimeUnit.SECONDS)).contains(next);
      assertThat(a.release(held)).isTrue();
      assertThat(leases.positions("a")).containsEntry(third, 1);
      assertThat(last.isDone()).isFalse();
      assertThat(b.release(next)).isTrue();
      assertThat(last.get(2, TimeUnit.SECONDS)).isPresent();
      assertThat(leases.positions("a")).isEmpty();
    }
  }

  @Test
  void countsOnlyTimeInTheQueueIncludingAnOpenWait() throws Exception {
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
         final Run a = open("a", first);
         final Run b = open("b", second)) {
      final UUID held = a.acquire().orElseThrow();
      final Future<Optional<UUID>> waiting = workers.submit(b::acquire);
      queued("b", second, 1);
      when(clock.instant()).thenReturn(NOW.plusSeconds(10));
      assertThat(b.waits()).containsExactly(new ResourceWait(NOW, NOW.plusSeconds(10)));
      when(clock.instant()).thenReturn(NOW.plusSeconds(25));
      a.release(held);
      assertThat(waiting.get(2, TimeUnit.SECONDS)).isPresent();
      when(clock.instant()).thenReturn(NOW.plusSeconds(30));
      assertThat(a.waits()).isEmpty();
      assertThat(b.waits()).containsExactly(new ResourceWait(NOW, NOW.plusSeconds(25)));
    }
  }

  @Test
  void grantsOnIncreaseAndDrainsAfterDecreaseWithoutReclaimingHolders() throws Exception {
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
         final Run a = open("a", first);
         final Run b = open("b", second);
         final Run c = open("c", third)) {
      final UUID initial = a.acquire().orElseThrow();
      final Future<Optional<UUID>> next = workers.submit(b::acquire);
      queued("b", second, 1);
      final Future<Optional<UUID>> last = workers.submit(c::acquire);
      queued("c", third, 2);
      leases.resize(new ResourceLimitChanged(2));
      final UUID other = next.get(2, TimeUnit.SECONDS).orElseThrow();
      leases.resize(new ResourceLimitChanged(1));
      assertThat(leases.occupancy()).isEqualTo(new Occupancy(2, Optional.of(1), 1));
      assertThat(a.acquire()).contains(initial);
      assertThat(b.acquire()).contains(other);
      a.close();
      assertThat(leases.positions("c")).containsEntry(third, 1);
      assertThat(b.release(other)).isTrue();
      assertThat(last.get(2, TimeUnit.SECONDS)).isPresent();
    }
  }

  @Test
  void staleReleasesAndLateCallsCannotChangeTheNextGrant() throws Exception {
    try (final Run owner = open("a", first); final Run other = open("a", first)) {
      final UUID firstId = owner.acquire().orElseThrow();
      assertThat(owner.release(firstId)).isTrue();
      final UUID secondId = owner.acquire().orElseThrow();
      assertThat(secondId).isNotEqualTo(firstId);
      assertThat(owner.release(firstId)).isFalse();
      assertThat(other.release(secondId)).isFalse();
      assertThat(owner.acquire()).contains(secondId);
      owner.close();
      assertThat(owner.acquire()).isEmpty();
      assertThat(owner.release(secondId)).isFalse();
      assertThat(other.acquire()).isPresent();
    }
  }

  @Test
  void timesOutBeforeTheRunDeadlineWithoutExpiringAHeldLease() throws Exception {
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
         final Run holder = open("a", first);
         final Run waiting = open("b", second);
         final Run shortRun = leases.open("c", third, Duration.ofSeconds(20), EXPIRES)) {
      final UUID held = holder.acquire().orElseThrow();
      final Future<Optional<UUID>> next = workers.submit(waiting::acquire);
      queued("b", second, 1);
      final Future<Optional<UUID>> last = workers.submit(shortRun::acquire);
      queued("c", third, 2);
      when(clock.instant()).thenReturn(NOW.plusSeconds(18));
      assertThat(leases.occupancy().waiting()).isOne();
      assertThat(leases.observePositions("c")).isEmpty();
      assertThat(leases.observePositions("b")).containsEntry(second, 1);
      assertThat(last.isDone()).isFalse();
      assertThat(leases.positions("c")).isEmpty();
      assertThat(last.get(2, TimeUnit.SECONDS)).isEmpty();
      when(clock.instant()).thenReturn(NOW.plusSeconds(3569));
      assertThat(leases.positions("b")).containsEntry(second, 1);
      when(clock.instant()).thenReturn(NOW.plusSeconds(3570));
      assertThat(holder.acquire()).contains(held);
      assertThat(holder.release(held)).isTrue();
      assertThat(next.get(2, TimeUnit.SECONDS)).isEmpty();
      assertThat(waiting.acquire()).isEmpty();
      assertThat(leases.positions("b")).isEmpty();
    }
  }

  @Test
  void credentialExpiryBoundsWaitingButOnlyCompletionReclaimsAnExpiredHolder() throws Exception {
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
         final Run holder = leases.open("a", first, TIMEOUT, NOW.plusSeconds(5));
         final Run waiting = leases.open("b", second, TIMEOUT, NOW.plusSeconds(5));
         final Run remaining = open("c", third)) {
      final UUID held = holder.acquire().orElseThrow();
      final Future<Optional<UUID>> expires = workers.submit(waiting::acquire);
      queued("b", second, 1);
      when(clock.instant()).thenReturn(NOW.plusSeconds(5));
      final Future<Optional<UUID>> next = workers.submit(remaining::acquire);
      queued("c", third, 1);
      assertThat(expires.get(2, TimeUnit.SECONDS)).isEmpty();
      assertThat(holder.release(held)).isFalse();
      holder.close();
      assertThat(next.get(2, TimeUnit.SECONDS)).isPresent();
    }
  }

  private Run open(String board, UUID exchange) {
    return leases.open(board, exchange, TIMEOUT, EXPIRES);
  }

  private void queued(String board, UUID id, int position) {
    await().pollInterval(Duration.ofMillis(5)).atMost(Duration.ofSeconds(2))
        .untilAsserted(() -> assertThat(leases.positions(board)).containsEntry(id, position));
  }
}
