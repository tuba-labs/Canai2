package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.ticket.execution.TestingOperations;

@Timeout(10)
class ManagedTestingCallsTest {
  private final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "fixture", null);
  private final UUID exchange = UUID.randomUUID();
  private final TestingTools.Call publish = new TestingTools.Call(board, exchange,
      Optional.of("a".repeat(40)), Optional.of("b".repeat(40)), List.of(), List.of());
  private final Run run = ResourceLeaseManager.service().open(board.id(), exchange,
      Duration.ofHours(1), Instant.now().plusSeconds(3600));
  private final AgentBoardMBean first = mock(AgentBoardMBean.class);
  private final AgentBoardMBean replacement = mock(AgentBoardMBean.class);
  private Optional<AgentBoardMBean> owner = Optional.of(first);
  private long elapsed;

  @Test
  void publicationWaitsForBothTheReplacementBoardAndItsWorker() {
    final String request = AgentJson.encode(publish);
    final String receipt = "PUBLISHED " + "c".repeat(40);
    when(first.integrate(request)).thenReturn("");
    when(replacement.integrate(request)).thenReturn("", receipt);
    final ManagedTestingCalls calls = calls(millis -> {
      elapsed += millis;
      owner = elapsed < 440_000 ? Optional.empty() : Optional.of(replacement);
    });
    assertThat(calls.invoke(publish, run)).isEqualTo(receipt);
    assertThat(elapsed).isBetween(440_000L, 442_000L);
    verify(first).integrate(request);
    verify(replacement, times(2)).integrate(request);
  }

  @Test
  void refreshCanResumeOnTheSameBoardWithoutHoldingAWritePermit() {
    final TestingTools.Call refresh = new TestingTools.Call(board, exchange,
        Optional.empty(), Optional.empty(), List.of(), List.of());
    final RestartAdmission gate = new RestartAdmission();
    final TestingOperations operations = mock(TestingOperations.class);
    final AgentBoard listener = new AgentBoard(gate, id -> Optional.of(board),
        null, null, null, operations, null, null);
    owner = Optional.of(listener);
    when(operations.invoke(board, exchange, refresh.source(), refresh.target(), List.of(),
        List.of())).thenReturn(Optional.empty(), Optional.of("READY"));
    final ManagedTestingCalls calls = calls(millis -> {
      gate.prepare();
      elapsed += millis;
    });
    assertThat(calls.invoke(refresh, run)).isEqualTo("READY");
    assertThat(elapsed).isEqualTo(100);
  }

  @Test
  void lostAcknowledgementNeverReplaysTheWriteOnANewOwner() {
    when(first.integrate(AgentJson.encode(publish))).thenAnswer(invocation -> {
      owner = Optional.of(replacement);
      throw new IllegalStateException("Disconnected after publishing");
    });
    assertThat(calls(millis -> elapsed += millis).invoke(publish, run)).isEqualTo("UNAVAILABLE");
    verifyNoInteractions(replacement);
    assertThat(elapsed).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"PUBLISHED", "ADVANCED", "BLOCKED", "NOT_AUTHORIZED", "UNAVAILABLE"})
  void terminalRepliesReturnImmediately(String reply) {
    when(first.integrate(AgentJson.encode(publish))).thenReturn(reply);
    assertThat(calls(millis -> elapsed += millis).invoke(publish, run)).isEqualTo(reply);
    assertThat(elapsed).isZero();
  }

  @Test
  void missingOwnerHasABoundedWait() {
    owner = Optional.empty();
    assertThat(calls(millis -> elapsed += millis).invoke(publish, run)).isEqualTo("UNAVAILABLE");
    assertThat(elapsed).isEqualTo(600_000L);
  }

  @Test
  void expiredCredentialStopsDispatch() {
    final Run expired = ResourceLeaseManager.service().open(board.id(), exchange,
        Duration.ofHours(1), Instant.EPOCH);
    assertThat(calls(millis -> elapsed += millis).invoke(publish, expired))
        .isEqualTo("RUN_CLOSED");
    verifyNoInteractions(first);
  }

  @Test
  void closedRunCannotPublishWhenTheOwnerReturns() {
    owner = Optional.empty();
    final ManagedTestingCalls calls = calls(millis -> {
      run.close();
      owner = Optional.of(replacement);
    });
    assertThat(calls.invoke(publish, run)).isEqualTo("RUN_CLOSED");
    verifyNoInteractions(replacement);
  }

  @Test
  void interruptionStopsWaiting() {
    owner = Optional.empty();
    final ManagedTestingCalls calls = calls(millis -> {
      throw new InterruptedException();
    });
    final String result = calls.invoke(publish, run);
    assertThat(Thread.interrupted()).isTrue();
    assertThat(result).isEqualTo("UNAVAILABLE");
  }

  private ManagedTestingCalls calls(ManagedTestingCalls.Pause pause) {
    return new ManagedTestingCalls(() -> owner, () -> Duration.ofMillis(elapsed).toNanos(), pause);
  }
}
