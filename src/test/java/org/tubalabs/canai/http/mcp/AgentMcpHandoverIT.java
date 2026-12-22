package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.management.remote.JMXConnector;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.agent.LocalJmx;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.integration.ai.McpConnection;

@Tag("manual-integration")
class AgentMcpHandoverIT {
  @Test
  @Timeout(90)
  void holdsTheSameHttpCallPastTheReadTimeoutUntilTheTicketReattaches() throws Exception {
    final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "fixture", null);
    final UUID exchange = UUID.randomUUID();
    final BoardMcpAccess access = new BoardMcpAccess(id -> Optional.of(board),
        ResourceLeaseManager.service(), new RestartAdmission());
    final AgentBoardMBean previous = mock(AgentBoardMBean.class);
    final AgentBoardMBean next = mock(AgentBoardMBean.class);
    final CountDownLatch waiting = new CountDownLatch(1);
    final String request = AgentJson.encode(new TestingTools.Call(board, exchange,
        Optional.empty(), Optional.empty(), List.of(), List.of()));
    when(previous.integrate(request)).thenAnswer(invocation -> {
      waiting.countDown();
      return "";
    });
    when(next.integrate(request)).thenReturn("READY");
    when(next.report(anyString())).thenReturn(true);
    try (final AgentBoardRoute route = new AgentBoardRoute();
         final AgentMcpListener listener = new AgentMcpListener(access, route);
         final McpConnection connection = access.connectWrite(board, Optional.empty(), exchange,
             Duration.ofMinutes(3), true).orElseThrow();
         final HttpClient client = HttpClient.newHttpClient()) {
      route.bind(new LocalJmx<>(mock(JMXConnector.class), previous));
      final HttpRequest call = HttpRequest.newBuilder(connection.endpoint())
          .header("Authorization", "Bearer " + connection.token())
          .header("Accept", "application/json, text/event-stream")
          .header("Content-Type", "application/json")
          .timeout(Duration.ofSeconds(70))
          .POST(HttpRequest.BodyPublishers.ofString("""
              {"jsonrpc":"2.0","id":1,"method":"tools/call",
               "params":{"name":"refresh_testing","arguments":{}}}
              """)).build();
      final CompletableFuture<HttpResponse<String>> reply = client.sendAsync(call,
          HttpResponse.BodyHandlers.ofString());
      assertThat(waiting.await(5, TimeUnit.SECONDS)).isTrue();
      assertThatThrownBy(() -> reply.get(46, TimeUnit.SECONDS))
          .isInstanceOf(TimeoutException.class);
      route.bind(new LocalJmx<>(mock(JMXConnector.class), next));
      final HttpResponse<String> response = reply.get(5, TimeUnit.SECONDS);
      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(new ObjectMapper().readTree(response.body()).at("/result/content/0/text")
          .asText()).isEqualTo("READY");
      verify(next).integrate(request);
    }
  }
}
