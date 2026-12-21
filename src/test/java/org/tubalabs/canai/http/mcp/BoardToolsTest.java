package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpStatelessServerHandler;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCRequest;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpStatelessServerTransport;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.mcp.McpUsage;
import org.tubalabs.canai.integration.ai.RunCounters;
import reactor.core.publisher.Mono;

class BoardToolsTest {
  @Test
  void discoversNewDefinitionsAndCountsAnExecutionExceptionOnce() {
    final BoardBaseDbo board = new BoardBaseDbo("new", "New", "remote", null);
    final Tool definition = Tool.builder("extra", Map.<String, Object>of("type", "object"))
        .description("Test registration").build();
    final BoardToolSet set = ignored -> List.of(new BoardTool(definition,
        BoardTool.Access.AUTHENTICATED, (context, request) -> {
          throw new IllegalStateException("Tool failed");
        }));
    final McpUsage usage = mock(McpUsage.class);
    final BoardTools tools = new BoardTools(List.of(set), usage);
    assertThat(tools.catalog(board).tools()).singleElement().satisfies(entry -> {
      assertThat(entry.name()).isEqualTo("extra");
      assertThat(entry.inputSchema()).isEqualTo(definition.inputSchema());
    });
    final McpStatelessServerTransport transport = mock(McpStatelessServerTransport.class);
    when(transport.closeGracefully()).thenReturn(Mono.empty());
    final McpStatelessSyncServer server = tools.server(transport, board);
    try {
      final ArgumentCaptor<McpStatelessServerHandler> captured =
          ArgumentCaptor.forClass(McpStatelessServerHandler.class);
      verify(transport).setMcpHandler(captured.capture());
      final RunCounters counters = new RunCounters();
      final Scope client = new Scope(board, Optional.empty(), Instant.MAX, Origin.MANAGED,
          Optional.empty(), Optional.empty(), Optional.of(counters));
      final McpTransportContext context = key -> client;
      final JSONRPCRequest request = new JSONRPCRequest("tools/call", 1, Map.of("name", "extra"));
      final JSONRPCResponse response = captured.getValue().handleRequest(context, request).block();
      assertThat(response.error()).isNotNull();
      assertThat(counters.snapshot().internal()).containsEntry("extra", 1L);
      assertThat(counters.snapshot().toolFailures()).isOne();
      verify(usage).read("new", "extra");
      verify(usage).trackingStarted();
      verify(usage).record(eq("new"), eq("extra"), eq(Origin.MANAGED), any(), eq(false));
      verifyNoMoreInteractions(usage);
    } finally {
      server.close();
    }
  }
}
