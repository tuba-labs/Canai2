package org.tubalabs.canai.app.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.TokenUsage;

class HarnessActivityTest {
  private final Clock clock = mock(Clock.class);
  private final HarnessActivity activity = new HarnessActivity(clock);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final HarnessRunManager runs =
      new HarnessRunManager(settings, Optional.empty(), activity);
  private final Harness harness = mock(Harness.class);
  private final Run chat = new Run();
  private final Run ticket = new Run();

  @Test
  void combinesConcurrentBoardsByReportTimeAndDeduplicatesEvenAfterExpiration() throws IOException {
    when(settings.loadScheduling()).thenReturn(BoardSettingsDbo.builder()
        .readOnlyParallelism(Optional.of(1)).build());
    when(harness.start(any())).thenReturn(chat, ticket);
    runs.start(harness, request(Access.READ_ONLY), board("a"), Optional.empty());
    runs.start(harness, request(Access.WORKSPACE_WRITE), board("b"), Optional.empty());
    assertThat(activity.running()).isEqualTo(2);
    assertThat(activity.lastMinute(0)).isEmpty();
    final TokenUsage first = new TokenUsage(1000, OptionalLong.of(400), 200);
    chat.observer.accept(first);
    assertThat(activity.lastMinute(0)).contains(first);
    when(clock.millis()).thenReturn(30_000L);
    final TokenUsage second = new TokenUsage(1200, OptionalLong.of(500), 210);
    chat.observer.accept(second);
    chat.observer.accept(first);
    chat.observer.accept(second);
    ticket.finish(new TokenUsage(10, OptionalLong.of(3), 1));
    assertThat(activity.running()).isOne();
    assertThat(activity.lastMinute(59_999))
        .contains(new TokenUsage(1210, OptionalLong.of(503), 211));
    assertThat(activity.lastMinute(60_000)).contains(new TokenUsage(210, OptionalLong.of(103), 11));
    when(clock.millis()).thenReturn(90_000L);
    chat.finish(second);
    assertThat(activity.lastMinute(90_000)).isEmpty();
    assertThat(activity.running()).isZero();
  }

  @Test
  void countsOnlyTheRemainingCompletionDeltaAndPreservesUnknownCacheAndZero() {
    activity.observe(chat);
    chat.observer.accept(TokenUsage.ZERO);
    assertThat(activity.lastMinute(0)).contains(TokenUsage.ZERO);
    chat.observer.accept(new TokenUsage(100, OptionalLong.of(4), 5));
    when(clock.millis()).thenReturn(60_000L);
    chat.finish(new TokenUsage(150, OptionalLong.empty(), 10));
    assertThat(activity.lastMinute(60_000)).contains(new TokenUsage(50, OptionalLong.empty(), 5));
    ticket.completion.complete(new HarnessResult("answer", Optional.empty(), Optional.empty()));
    activity.observe(ticket);
    assertThat(activity.running()).isZero();
    assertThat(activity.lastMinute(120_000)).isEmpty();
  }

  @Test
  void failedLaunchAndCancellationTrackActualProcessLifetimeWithoutChangingFailures() {
    final HarnessRequest request = request(Access.WORKSPACE_WRITE);
    final AgentException failure = new AgentException("failed");
    when(harness.start(request)).thenThrow(failure).thenReturn(ticket);
    assertThatThrownBy(() -> runs.start(harness, request)).isSameAs(failure);
    assertThat(activity.running()).isZero();
    runs.cancel(runs.start(harness, request));
    assertThat(activity.running()).isOne();
    ticket.observer.accept(new TokenUsage(5, OptionalLong.empty(), 2));
    ticket.completion.completeExceptionally(failure);
    runs.awaitCancellations();
    assertThatThrownBy(ticket.completion::join).hasCause(failure);
    assertThat(activity.running()).isZero();
    assertThat(activity.lastMinute(0)).contains(new TokenUsage(5, OptionalLong.empty(), 2));
  }

  @Test
  void brokenMeasurementCannotInterruptStreamingOrReplaceTheResult() {
    when(clock.millis()).thenThrow(new IllegalStateException("unavailable"));
    activity.observe(chat);
    chat.observer.accept(TokenUsage.ZERO);
    chat.finish(new TokenUsage(10, OptionalLong.empty(), 5));
    assertThat(chat.completion.join().response()).isEqualTo("answer");
    assertThat(activity.running()).isZero();
  }

  private static BoardBaseDbo board(String name) {
    return new BoardBaseDbo(name, name, "git", null);
  }

  private static HarnessRequest request(Access access) {
    return new HarnessRequest(new EngineChoice("test", null, null), "prompt",
        Path.of("workspace"), Path.of("run"), access);
  }

  private static final class Run implements HarnessRun {
    private final CompletableFuture<HarnessResult> completion = new CompletableFuture<>();
    private Consumer<TokenUsage> observer;

    @Override
    public CompletableFuture<HarnessResult> completion() {
      return completion;
    }

    @Override
    public void onUsage(Consumer<TokenUsage> observer) {
      this.observer = observer;
    }

    @Override
    public void cancel() {
      // The process is still stopping.
    }

    void finish(TokenUsage total) {
      completion.complete(new HarnessResult("answer", Optional.empty(), Optional.of(total)));
    }
  }
}
