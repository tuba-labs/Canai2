package org.tubalabs.canai.app.ticket.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.ticket.execution.TicketProgress.Estimate;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.activity.AgentActivity;
import org.tubalabs.canai.integration.ai.activity.LiveActivity;
import org.tubalabs.canai.integration.ai.activity.WhipReaction;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

@Timeout(10)
class TicketProgressTest {
  private static final String BOARD = "team";
  private static final String TICKET = "CA-261219-ABC234";
  private static final PromptType STEP = PromptType.IMPLEMENTATION_RESUME;
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final ResourceLeaseManager leases = new ResourceLeaseManager(settings);
  private final TicketProgress progress = new TicketProgress(leases);
  private final TicketPromptRequestDbo request = new TicketPromptRequestDbo(new TicketId(TICKET),
      UUID.randomUUID(), STEP, "fixture", new EngineChoice("fixture", null, null),
      OffsetDateTime.now(), Optional.empty());

  @Test
  void classificationAppearsInStatisticsWithoutReplacingBoardEstimates() {
    final HarnessRun run = mock(HarnessRun.class);
    final TicketPromptRequestDbo classification = request.toBuilder()
        .type(PromptType.TICKET_CLASSIFICATION).build();
    progress.start(BOARD, classification, run);
    assertThat(progress.running(BOARD, request.ticketId())).contains(request.id());
    assertThat(progress.forBoard(BOARD)).isEmpty();
    progress.stop(BOARD, classification, run);
    assertThat(progress.running(BOARD, request.ticketId())).isEmpty();
  }

  @Test
  void liveTimingIsScopedToTheActiveBoardTicketAndExchange() {
    final HarnessRun process = mock(HarnessRun.class);
    final RunTiming timing = new RunTiming(200, 0, 0, OptionalLong.empty(),
        OptionalLong.empty(), OptionalLong.of(170));
    when(process.timing()).thenReturn(Optional.of(timing));
    progress.start(BOARD, request, process);
    assertThat(progress.timing(BOARD, request.ticketId(), request.id())).contains(timing);
    assertThat(progress.timing("other", request.ticketId(), request.id())).isEmpty();
    assertThat(progress.timing(BOARD, request.ticketId(), UUID.randomUUID())).isEmpty();
    progress.stop(BOARD, request, process);
    assertThat(progress.timing(BOARD, request.ticketId(), request.id())).isEmpty();
  }

  @Test
  void showsGlobalPositionBeforeAnyEstimateAndRestoresTheMatchingAttempt() throws Exception {
    final long start = request.timestamp().toInstant().toEpochMilli();
    when(settings.loadScheduling()).thenReturn(BoardSettingsDbo.builder()
        .maxResourceLeases(Optional.of(1)).build());
    final HarnessRun process = mock(HarnessRun.class);
    progress.start(BOARD, request, process);
    assertThat(progress.forBoard(BOARD)).isEmpty();
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
         final Run holder = open("first", UUID.randomUUID());
         final Run preceding = open("other", request.id());
         final Run current = open(BOARD, request.id())) {
      holder.acquire().orElseThrow();
      final Future<Optional<UUID>> ahead = pool.submit(preceding::acquire);
      await().until(() -> leases.positions("other").containsKey(request.id()));
      assertThat(progress.forBoard(BOARD)).isEmpty();
      final Future<Optional<UUID>> queued = pool.submit(current::acquire);
      await().untilAsserted(() -> assertThat(progress.forBoard(BOARD))
          .containsEntry(TICKET, new Estimate(STEP, null, 2, start)));
      when(process.progress()).thenReturn(OptionalInt.of(42));
      preceding.close();
      assertThat(ahead.get(2, TimeUnit.SECONDS)).isEmpty();
      assertThat(progress.forBoard(BOARD))
          .containsEntry(TICKET, new Estimate(STEP, null, 1, start));
      holder.close();
      assertThat(queued.get(2, TimeUnit.SECONDS)).isPresent();
      assertThat(progress.forBoard(BOARD))
          .containsEntry(TICKET, new Estimate(STEP, 42, null, start));
      progress.stop(BOARD, request, process);
      assertThat(progress.forBoard(BOARD)).isEmpty();
      assertThat(current.acquire()).isEqualTo(queued.get());
    }
  }

  @Test
  void previousExchangeCannotMaskTheNextAttemptOrRemoveItOnStop() throws Exception {
    when(settings.loadScheduling()).thenReturn(BoardSettingsDbo.builder()
        .maxResourceLeases(Optional.of(1)).build());
    final HarnessRun first = mock(HarnessRun.class);
    final HarnessRun second = mock(HarnessRun.class);
    final WhipReaction reaction = new WhipReaction(UUID.randomUUID(), 1,
        List.of("EEP! Tests!", "My circuits are busy!", "I AM THE TEST!"));
    when(first.progress()).thenReturn(OptionalInt.of(0));
    when(first.activity()).thenReturn(Optional.of(new LiveActivity(AgentActivity.CODING, 123,
        Optional.of("Writing tests"), Optional.of(reaction))));
    when(second.progress()).thenReturn(OptionalInt.of(0));
    progress.start(BOARD, request, first);
    assertThat(progress.forBoard(BOARD).get(TICKET).activity().whip()).isEqualTo(reaction);
    assertThat(progress.forBoard("other")).isEmpty();
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
         final Run holder = open(BOARD, UUID.randomUUID());
         final Run previous = open(BOARD, request.id())) {
      holder.acquire().orElseThrow();
      pool.submit(previous::acquire);
      await().until(() -> leases.positions(BOARD).containsKey(request.id()));
      assertThat(progress.forBoard(BOARD).get(TICKET).activity())
          .isEqualTo(new TicketProgress.Activity("Coding", 123, "Writing tests"));
      final OffsetDateTime restart = request.timestamp().plusMinutes(5);
      progress.start(BOARD, request.toBuilder().id(UUID.randomUUID()).timestamp(restart).build(),
          second);
      progress.stop(BOARD, request, first);
      assertThat(progress.forBoard(BOARD)).containsEntry(TICKET,
          new Estimate(STEP, 0, null, restart.toInstant().toEpochMilli()));
    }
  }

  @Test
  void keepsOnlySafeStatusOnTheLiveAttempt() {
    final HarnessRun run = mock(HarnessRun.class);
    when(run.progress()).thenReturn(OptionalInt.of(55));
    when(run.activity()).thenReturn(Optional.of(
        new LiveActivity(AgentActivity.CODING, 123, Optional.of("Updating the view"))));
    progress.start(BOARD, request, run);
    assertThat(progress.forBoard(BOARD).get(TICKET).activity())
        .isEqualTo(new TicketProgress.Activity("Coding", 123, "Updating the view"));
    when(run.activity()).thenReturn(Optional.of(
        new LiveActivity(AgentActivity.CODING, 123, Optional.of("Updating the view"),
            Optional.of(new WhipReaction(UUID.randomUUID(), 1,
                List.of("EEP!", "Bearer example"))))));
    assertThat(progress.forBoard(BOARD).get(TICKET).activity().whip()).isNull();
    assertThat(progress.forBoard(BOARD).get(TICKET).activity().status())
        .isEqualTo("Updating the view");
    when(run.activity()).thenReturn(Optional.of(
        new LiveActivity(AgentActivity.CODING, 123, Optional.of("Bearer example"))));
    assertThat(progress.forBoard(BOARD).get(TICKET).activity().status()).isNull();
    progress.stop(BOARD, request, run);
    assertThat(progress.forBoard(BOARD)).isEmpty();
  }

  private Run open(String board, UUID exchange) {
    return leases.open(board, exchange, Duration.ofMinutes(1), Instant.now().plusSeconds(120));
  }
}
