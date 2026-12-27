package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import java.io.IOException;
import java.lang.reflect.UndeclaredThrowableException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.management.MBeanServerConnection;
import javax.management.ObjectName;
import javax.management.remote.JMXConnector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.agent.LocalJmx;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.mcp.McpUsage;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.ticket.execution.TestingOperations;
import org.tubalabs.canai.integration.ai.HarnessInteraction.Input;
import org.tubalabs.canai.integration.ai.HarnessInteraction.Output;
import org.tubalabs.canai.integration.ai.codex.CodexInteraction;

@Timeout(10)
class AgentBoardRouteTest {
  private final BoardBaseDbo board = new BoardBaseDbo("canai", "Canai", "fixture", null);
  private final AgentBoardRoute route = new AgentBoardRoute();
  private final UUID exchange = UUID.randomUUID();
  private final Run run = ResourceLeaseManager.service().open(board.id(), exchange,
      Duration.ofMinutes(30), Instant.now().plusSeconds(3600));
  private final Scope scope = new Scope(board, Optional.of("a".repeat(40)), Instant.MAX,
      Origin.MANAGED, Optional.of(run), Optional.of(exchange), Optional.empty());
  private final AgentBoardMBean first = mock(AgentBoardMBean.class);
  private final AgentBoardMBean next = mock(AgentBoardMBean.class);
  private final JMXConnector stale = mock(JMXConnector.class);
  private final JMXConnector fresh = mock(JMXConnector.class);

  @BeforeEach
  void usageDelivered() {
    when(first.report(anyString())).thenReturn(true);
    when(next.report(anyString())).thenReturn(true);
  }

  @AfterEach
  void close() {
    route.close();
    run.close();
  }

  @Test
  void newOwnerCanDecideAPendingCommandWithoutWideningAccess() throws Exception {
    route.bind(new BoardCallbackLink(() -> new LocalJmx<>(stale, application())));
    final JsonNode event = AgentJson.decode("""
        {"method":"item/commandExecution/requestApproval","id":22,
         "params":{"threadId":"chat","turnId":"turn","itemId":"run","cwd":"/work",
                   "command":"run --check","reason":"Verify","_meta":{"secret":"private"}}}
        """, JsonNode.class);
    final Output question = interact(CodexInteraction.setup(true).initial(), event, null, false);
    assertThat(question.reply()).isEmpty();
    assertThat(question.prompts()).hasSize(1);
    assertThat(AgentJson.encode(question.prompts())).contains("run --check")
        .doesNotContain("private");
    final UUID id = question.prompts().keySet().iterator().next();

    route.bind(new BoardCallbackLink(() -> new LocalJmx<>(fresh, application())));
    final Output decision = interact(question.state(), null, id, true);
    assertThat(decision.prompts()).isEmpty();
    assertThat(decision.reply())
        .isEqualTo(Map.of("id", 22, "result", Map.of("decision", "accept")));
    assertThat(interact(decision.state(), null, id, true).reply()).isEmpty();
    assertThat(interact(decision.state(), event, null, false).prompts()).isEmpty();
    final Output disabled = interact(CodexInteraction.setup(false).initial(), event, null, false);
    assertThat(disabled.handled()).isFalse();
    assertThat(disabled.prompts()).isEmpty();
  }

  private AgentBoard application() {
    return new AgentBoard(new RestartAdmission(), key -> Optional.of(board), mock(BoardTools.class),
        mock(McpUsage.class), mock(TestingOperations.class));
  }

  private Output interact(JsonNode state, JsonNode event, UUID decision, boolean allow) {
    final Input input = new Input("chat", "turn", state, event, decision, allow);
    return AgentJson.decode(route.interact(AgentJson.encode(input)), Output.class);
  }

  @Test
  void onlyTheCurrentOwnerCanAnswerAnOpaqueProviderRequest() throws Exception {
    final String input = "new provider event";
    final String reply = "new provider reply";
    when(first.interact(input)).thenAnswer(call -> {
      route.bind(new BoardCallbackLink(() -> new LocalJmx<>(fresh, next)));
      return "retired reply";
    });
    when(next.interact(input)).thenReturn(reply);
    route.bind(new BoardCallbackLink(() -> new LocalJmx<>(stale, first)));
    assertThat(route.interact(input)).isEqualTo(reply);
    verify(first).interact(input);
    verify(next).interact(input);
  }

  @Test
  void sameBoardReconnectsForParallelReadsWithoutChangingTheKnowledgeRevision() throws Exception {
    final AtomicInteger opens = new AtomicInteger();
    final Map<String, Object> args = Map.of("id", UUID.randomUUID().toString());
    final String request = AgentJson.encode(new AgentBoardMBean.Request(board, scope.revision(),
        "get_product_knowledge", args, Map.of()));
    when(first.read(request)).thenThrow(disconnected());
    when(next.read(request)).thenReturn(AgentJson.encode(
        CallToolResult.builder().addTextContent("Pinned knowledge").isError(false).build()));
    route.bind(new BoardCallbackLink(() -> switch (opens.incrementAndGet()) {
      case 1 -> new LocalJmx<>(stale, first);
      case 2 -> throw new IOException("Board not ready");
      default -> new LocalJmx<>(fresh, next);
    }));
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      final List<Future<CallToolResult>> reads = new ArrayList<>();
      for (int i = 0; i < 8; i++) {
        reads.add(pool.submit(() -> call("get_product_knowledge", args)));
      }
      for (final Future<CallToolResult> read : reads) {
        assertThat(read.get(5, TimeUnit.SECONDS).content().toString()).contains("Pinned knowledge");
      }
    }
    assertThat(opens.get()).isEqualTo(3);
    verify(stale, timeout(2000)).close();
  }

  @Test
  void reconnectsBeforeDispatchingGitWorkOnABrokenLink() throws Exception {
    when(stale.getMBeanServerConnection()).thenThrow(new IOException("Lost connection"));
    ready(fresh);
    when(next.execute(anyString())).thenReturn(reply("READY"));
    bindBoth();
    assertThat(call("refresh_testing", Map.of()).content().toString()).contains("READY");
    verify(first, never()).execute(anyString());
    verify(next).execute(anyString());
  }

  @Test
  void lostPublishReplyIsNeverReplayedAndTheNextRefreshCanReconcile() throws Exception {
    ready(stale);
    ready(fresh);
    when(first.execute(anyString())).thenThrow(disconnected());
    when(next.execute(anyString())).thenReturn(reply("PUBLISHED"));
    bindBoth();
    assertThat(call("publish_testing", Map.of("source", "a".repeat(40),
        "target", "b".repeat(40), "reviewedFiles", List.of())).content().toString())
        .contains("UNAVAILABLE");
    verify(first).execute(anyString());
    verify(next, never()).execute(anyString());
    assertThat(call("refresh_testing", Map.of()).content().toString()).contains("PUBLISHED");
    verify(next).execute(AgentJson.encode(new AgentBoardMBean.Execution(
        new AgentBoardMBean.Request(board, scope.revision(), "refresh_testing", Map.of(), Map.of()),
        exchange)));
  }

  @Test
  void lateReconnectCannotReviveReplacedOwner() throws Exception {
    final CountDownLatch attaching = new CountDownLatch(1);
    final CountDownLatch finish = new CountDownLatch(1);
    final AtomicInteger opens = new AtomicInteger();
    final JMXConnector late = mock(JMXConnector.class);
    when(first.read(anyString())).thenThrow(disconnected());
    when(next.read(anyString())).thenReturn(AgentJson.encode(
        CallToolResult.builder().addTextContent("Replacement").isError(false).build()));
    route.bind(new BoardCallbackLink(() -> {
      if (opens.incrementAndGet() == 1) {
        return new LocalJmx<>(stale, first);
      }
      attaching.countDown();
      try {
        finish.await(5, TimeUnit.SECONDS);
      } catch (final InterruptedException interrupted) {
        Thread.currentThread().interrupt();
        throw new IOException(interrupted);
      }
      return new LocalJmx<>(late, first);
    }));
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<CallToolResult> pending = pool.submit(() -> call("list_categories", Map.of()));
      try {
        assertThat(attaching.await(3, TimeUnit.SECONDS)).isTrue();
        route.bind(new BoardCallbackLink(() -> new LocalJmx<>(fresh, next)));
      } finally {
        finish.countDown();
      }
      assertThat(pending.get(3, TimeUnit.SECONDS).content().toString()).contains("Replacement");
      verify(late, timeout(2000)).close();
      verify(first).read(anyString());
    }
  }

  @Test
  void closeDuringReadinessProbePreventsGitDispatch() throws Exception {
    final MBeanServerConnection server = mock(MBeanServerConnection.class);
    when(stale.getMBeanServerConnection()).thenReturn(server);
    when(server.isRegistered(new ObjectName(AgentBoardMBean.NAME))).thenAnswer(call -> {
      run.close();
      return true;
    });
    bindBoth();
    assertThat(call("refresh_testing", Map.of()).content().toString()).contains("RUN_CLOSED");
    verify(first, never()).execute(anyString());
  }

  private void bindBoth() throws IOException {
    when(first.read(anyString())).thenReturn(AgentBoardMBean.IMPLEMENTATION);
    when(next.read(anyString())).thenReturn(AgentBoardMBean.IMPLEMENTATION);
    final AtomicInteger opens = new AtomicInteger();
    route.bind(new BoardCallbackLink(() -> opens.incrementAndGet() == 1
        ? new LocalJmx<>(stale, first) : new LocalJmx<>(fresh, next)));
  }

  private static void ready(JMXConnector jmx) throws Exception {
    final MBeanServerConnection server = mock(MBeanServerConnection.class);
    when(jmx.getMBeanServerConnection()).thenReturn(server);
    when(server.isRegistered(new ObjectName(AgentBoardMBean.NAME))).thenReturn(true);
  }

  private static UndeclaredThrowableException disconnected() {
    return new UndeclaredThrowableException(new IOException("Connection lost"));
  }

  private CallToolResult call(String name, Map<String, Object> args) {
    return route.call(scope, new CallToolRequest(name, args, Map.of()));
  }

  private static String reply(String text) {
    return AgentJson.encode(CallToolResult.builder().addTextContent(text).isError(false).build());
  }
}
