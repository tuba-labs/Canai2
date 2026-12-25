package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.management.MBeanServerConnection;
import javax.management.ObjectName;
import javax.management.remote.JMXConnector;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.agent.LocalJmx;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.ai.McpConnection;

@Tag("manual-integration")
class AgentMcpHandoverIT {
  @Test
  void investigationKeepsItsEndpointWhenTheApplicationCredentialChanges(@TempDir Path temp)
      throws Exception {
    final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "fixture", null);
    final BoardMcpAccess access = new BoardMcpAccess(id -> Optional.of(board),
        ResourceLeaseManager.service(), new RestartAdmission());
    final AgentBoardMBean app = mock(AgentBoardMBean.class);
    when(app.read(anyString())).thenReturn(AgentJson.encode(
        CallToolResult.builder().isError(false).addTextContent("Categories").build()));
    when(app.report(anyString())).thenReturn(true);
    try (final AgentBoardRoute route = new AgentBoardRoute();
         final AgentMcpListener listener = new AgentMcpListener(access, route,
             new CanaiRuntimeDirectory("", temp.toString()));
         final McpConnection first = access.connect(board, Optional.empty()).orElseThrow();
         final CallRelay relay = new CallRelay(first);
         final McpConnection stable = relay.connection();
         final HttpClient client = HttpClient.newHttpClient()) {
      route.bind(link(app));
      assertReply(invoke(client, stable, "list_categories"), "Categories");
      relay.detach();
      first.close();
      final CompletableFuture<HttpResponse<String>> call = invoke(client, stable, "list_categories");
      try (final McpConnection next = access.connect(board, Optional.empty()).orElseThrow()) {
        relay.bind(next);
        assertReply(call, "Categories");
        assertThat(invoke(client, first, "list_categories").get(5, TimeUnit.SECONDS).statusCode())
            .isEqualTo(401);
      }
    }
  }

  @Test
  @Timeout(90)
  void holdsTheSameHttpCallPastTheReadTimeoutUntilTheTicketReattaches(@TempDir Path temp)
      throws Exception {
    final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "fixture", null);
    final UUID exchange = UUID.randomUUID();
    final BoardMcpAccess access = new BoardMcpAccess(id -> Optional.of(board),
        ResourceLeaseManager.service(), new RestartAdmission());
    final AgentBoardMBean previous = mock(AgentBoardMBean.class);
    final AgentBoardMBean next = mock(AgentBoardMBean.class);
    final CountDownLatch reading = new CountDownLatch(1);
    final CountDownLatch testing = new CountDownLatch(1);
    final AgentBoardMBean.Request refresh = new AgentBoardMBean.Request(board, Optional.empty(),
        "refresh_testing", Map.of(), null);
    final String request = AgentJson.encode(new AgentBoardMBean.Execution(refresh, exchange));
    when(previous.execute(request)).thenAnswer(invocation -> {
      testing.countDown();
      return "";
    });
    when(previous.read(anyString())).thenAnswer(invocation -> {
      if (AgentJson.encode(refresh).equals(invocation.getArgument(0))) {
        return AgentBoardMBean.IMPLEMENTATION;
      }
      reading.countDown();
      return "";
    });
    when(next.read(anyString())).thenReturn(AgentJson.encode(
        CallToolResult.builder().isError(false).addTextContent("Categories").build()));
    when(next.execute(request)).thenReturn(AgentJson.encode(
        CallToolResult.builder().isError(false).addTextContent("READY").build()));
    when(next.report(anyString())).thenReturn(true);
    try (final AgentBoardRoute route = new AgentBoardRoute();
         final AgentMcpListener listener = new AgentMcpListener(access, route,
             new CanaiRuntimeDirectory("", temp.toString()));
         final McpConnection connection = access.connectWrite(board, Optional.empty(), exchange,
             Duration.ofMinutes(3), true).orElseThrow();
         final HttpClient client = HttpClient.newHttpClient()) {
      route.bind(link(previous));
      final CompletableFuture<HttpResponse<String>> reply = invoke(client, connection,
          "refresh_testing");
      final CompletableFuture<HttpResponse<String>> read = invoke(client, connection,
          "list_categories");
      assertThat(testing.await(5, TimeUnit.SECONDS)).isTrue();
      assertThat(reading.await(5, TimeUnit.SECONDS)).isTrue();
      assertThatThrownBy(() -> reply.get(46, TimeUnit.SECONDS))
          .isInstanceOf(TimeoutException.class);
      assertThat(read).isNotDone();
      route.bind(link(next));
      assertReply(reply, "READY");
      assertReply(read, "Categories");
      verify(next).execute(request);
      verify(next).read(anyString());
    }
  }

  private static CompletableFuture<HttpResponse<String>> invoke(HttpClient client,
      McpConnection connection, String tool) {
    final HttpRequest call = HttpRequest.newBuilder(connection.endpoint())
        .header("Authorization", "Bearer " + connection.token())
        .header("Accept", "application/json, text/event-stream")
        .header("Content-Type", "application/json")
        .timeout(Duration.ofSeconds(70))
        .POST(HttpRequest.BodyPublishers.ofString("""
            {"jsonrpc":"2.0","id":"%s","method":"tools/call",
             "params":{"name":"%s","arguments":{}}}
            """.formatted(tool, tool))).build();
    return client.sendAsync(call, HttpResponse.BodyHandlers.ofString());
  }

  private static void assertReply(CompletableFuture<HttpResponse<String>> reply, String expected)
      throws Exception {
    final HttpResponse<String> response = reply.get(5, TimeUnit.SECONDS);
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(new ObjectMapper().readTree(response.body()).at("/result/content/0/text")
        .asText()).isEqualTo(expected);
  }

  private static BoardCallbackLink link(AgentBoardMBean api) throws Exception {
    final JMXConnector jmx = mock(JMXConnector.class);
    final MBeanServerConnection server = mock(MBeanServerConnection.class);
    when(jmx.getMBeanServerConnection()).thenReturn(server);
    when(server.isRegistered(new ObjectName(AgentBoardMBean.NAME))).thenReturn(true);
    return new BoardCallbackLink(() -> new LocalJmx<>(jmx, api));
  }
}
