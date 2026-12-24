package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.mcp.McpUsage;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.ticket.execution.TestingOperations;

class AgentBoardTest {
  @Test
  @Timeout(10)
  void admittedPublicationFinishesBeforeHandover() throws Exception {
    final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "fixture", null);
    final UUID exchange = UUID.randomUUID();
    final RestartAdmission admission = new RestartAdmission();
    final TestingOperations testing = mock(TestingOperations.class);
    final AgentBoard listener = new AgentBoard(admission, id -> Optional.of(board),
        null, null, null, testing, null, null);
    final TestingTools.Call call = new TestingTools.Call(board, exchange,
        Optional.of("a".repeat(40)), Optional.of("b".repeat(40)), List.of(), List.of());
    final CountDownLatch publishing = new CountDownLatch(1);
    final CountDownLatch finish = new CountDownLatch(1);
    when(testing.invoke(board, exchange, call.source(), call.target(), List.of(), List.of()))
        .thenAnswer(invocation -> {
          publishing.countDown();
          assertThat(finish.await(5, TimeUnit.SECONDS)).isTrue();
          return Optional.of("PUBLISHED");
        });
    try (final ExecutorService tasks = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<String> result = tasks.submit(() -> listener.integrate(AgentJson.encode(call)));
      assertThat(publishing.await(5, TimeUnit.SECONDS)).isTrue();
      admission.beginPreparation();
      final CountDownLatch preparing = new CountDownLatch(1);
      final Future<Void> prepared = tasks.submit(() -> {
        synchronized (admission) {
          preparing.countDown();
          admission.awaitPrepared();
          assertThat(finish.getCount()).isZero();
        }
        return null;
      });
      try {
        assertThat(preparing.await(2, TimeUnit.SECONDS)).isTrue();
        // Reading status takes the monitor released by awaitPrepared while the write is pending.
        assertThat(admission.status().aiPaused()).isTrue();
        assertThat(prepared.isDone()).isFalse();
        assertThat(result.isDone()).isFalse();
      } finally {
        finish.countDown();
      }
      assertThat(result.get(2, TimeUnit.SECONDS)).isEqualTo("PUBLISHED");
      prepared.get(2, TimeUnit.SECONDS);
      assertThat(admission.status().aiPaused()).isFalse();
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void managedPublicationChecksRegistrationAndWaitsForTheNextOwnerAtHandover(boolean micro) {
    final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "fixture", null);
    final UUID exchange = UUID.randomUUID();
    final RestartAdmission admission = new RestartAdmission();
    final TestingOperations testing = mock(TestingOperations.class);
    final AgentBoard listener = new AgentBoard(admission, id -> Optional.of(board),
        mock(BoardTicketTools.class), mock(KnowledgeTools.class), mock(McpUsage.class), testing,
        mock(CodebaseTools.class), mock(BoardStatusTools.class));
    final Optional<String> source = Optional.of("a".repeat(40));
    final Optional<String> target = Optional.of("b".repeat(40));
    final List<String> files = micro ? List.of("style.css") : List.of();
    final List<?> goals = micro ? List.of() : List.of(Map.of("goalId", UUID.randomUUID().toString(),
        "verdict", "PASSED", "comment", "Opened settings", "observed", "Region visible"));
    final String request = AgentJson.encode(
        new TestingTools.Call(board, exchange, source, target, files, goals));
    final String receipt = "PUBLISHED " + "c".repeat(40);
    when(testing.invoke(board, exchange, source, target, files, goals))
        .thenReturn(Optional.of(receipt));
    assertThat(listener.integrate(request)).isEqualTo(receipt);
    final BoardBaseDbo changed = board.toBuilder().gitPath("other").build();
    assertThat(listener.integrate(AgentJson.encode(
        new TestingTools.Call(changed, exchange, source, target, files, goals))))
        .isEqualTo("NOT_AUTHORIZED");
    admission.beginPreparation();
    admission.request();
    assertThat(listener.integrate(request)).isEmpty();
    verify(testing).invoke(board, exchange, source, target, files, goals);
    verifyNoMoreInteractions(testing);
  }
}
