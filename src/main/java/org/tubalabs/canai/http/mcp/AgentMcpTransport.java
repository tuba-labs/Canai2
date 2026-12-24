package org.tubalabs.canai.http.mcp;

import static io.modelcontextprotocol.spec.McpSchema.METHOD_TOOLS_CALL;
import static io.modelcontextprotocol.spec.McpSchema.METHOD_TOOLS_LIST;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.TypeRef;
import io.modelcontextprotocol.server.McpStatelessServerHandler;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.ErrorCodes;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCNotification;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCRequest;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse.JSONRPCError;
import io.modelcontextprotocol.spec.McpSchema.ListToolsResult;
import io.modelcontextprotocol.spec.McpStatelessServerTransport;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;
import reactor.core.publisher.Mono;

/** Keep lease and timing tools local. The current board owns all other definitions and calls. */
record AgentMcpTransport(McpStatelessServerTransport delegate, AgentBoardRoute route,
                         List<BoardTool> local) implements McpStatelessServerTransport {
  @Override
  public void setMcpHandler(McpStatelessServerHandler handler) {
    delegate.setMcpHandler(new Relay(handler));
  }

  @Override
  public List<String> protocolVersions() {
    return delegate.protocolVersions();
  }

  @Override
  public Mono<Void> closeGracefully() {
    return delegate.closeGracefully();
  }

  private final class Relay implements McpStatelessServerHandler {
    private final McpStatelessServerHandler handler;

    private Relay(McpStatelessServerHandler handler) {
      this.handler = handler;
    }

    @Override
    public Mono<JSONRPCResponse> handleRequest(McpTransportContext context, JSONRPCRequest request) {
      final Optional<Scope> scope = BoardMcpController.scope(context);
      if (scope.isPresent() && METHOD_TOOLS_LIST.equals(request.method())) {
        return handler.handleRequest(context, request)
            .map(response -> list(scope.orElseThrow(), response));
      }
      if (scope.isPresent() && METHOD_TOOLS_CALL.equals(request.method())) {
        final CallToolRequest call;
        try {
          call = McpJsonDefaults.getMapper().convertValue(request.params(),
              new TypeRef<CallToolRequest>() {});
        } catch (final IllegalArgumentException invalid) {
          return Mono.just(new JSONRPCResponse(request.jsonrpc(), request.id(), null,
              new JSONRPCError(ErrorCodes.INVALID_PARAMS, "Invalid tool request.")));
        }
        if (call != null && local.stream()
            .noneMatch(t -> t.definition().name().equals(call.name()))) {
          return Mono.fromSupplier(() -> new JSONRPCResponse(request.jsonrpc(), request.id(),
              route.call(scope.orElseThrow(), call), null));
        }
      }
      return handler.handleRequest(context, request);
    }

    private JSONRPCResponse list(Scope scope, JSONRPCResponse response) {
      if (!(response.result() instanceof ListToolsResult nativeTools)) {
        return response;
      }
      final Optional<ListToolsResult> board = route.tools(scope);
      if (board.isEmpty()) {
        return new JSONRPCResponse(response.jsonrpc(), response.id(), null,
            new JSONRPCError(-32001, "Canai tool discovery temporarily unavailable."));
      }
      final ListToolsResult tools = new ListToolsResult(Stream.concat(
          board.orElseThrow().tools().stream(), nativeTools.tools().stream()).toList(), null);
      return new JSONRPCResponse(response.jsonrpc(), response.id(), tools, null);
    }

    @Override
    public Mono<Void> handleNotification(McpTransportContext context, JSONRPCNotification event) {
      return handler.handleNotification(context, event);
    }
  }
}
