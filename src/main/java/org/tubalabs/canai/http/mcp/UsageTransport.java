package org.tubalabs.canai.http.mcp;

import static io.modelcontextprotocol.spec.McpSchema.METHOD_TOOLS_CALL;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpStatelessServerHandler;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCNotification;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCRequest;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse;
import io.modelcontextprotocol.spec.McpStatelessServerTransport;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;
import reactor.core.publisher.Mono;

/** Observe dispatch because the SDK can return a schema error before the tool handler runs. */
record UsageTransport(McpStatelessServerTransport delegate, Set<String> registered, ToolUsage usage)
    implements McpStatelessServerTransport {
  @Override
  public void setMcpHandler(McpStatelessServerHandler handler) {
    delegate.setMcpHandler(new Observer(handler, registered, usage));
  }

  @Override
  public List<String> protocolVersions() {
    return delegate.protocolVersions();
  }

  @Override
  public Mono<Void> closeGracefully() {
    return delegate.closeGracefully();
  }

  private record Observer(McpStatelessServerHandler handler, Set<String> registered,
                          ToolUsage usage) implements McpStatelessServerHandler {
    @Override
    public Mono<JSONRPCResponse> handleRequest(McpTransportContext context,
        JSONRPCRequest request) {
      final Optional<Scope> scope = BoardMcpController.scope(context);
      if (scope.isEmpty() || !METHOD_TOOLS_CALL.equals(request.method())
          || !(request.params() instanceof Map<?, ?> params)
          || !(params.get("name") instanceof String name) || !registered.contains(name)) {
        return handler.handleRequest(context, request);
      }
      final Scope client = scope.orElseThrow();
      final Instant invoked = Instant.now();
      return Mono.defer(() -> handler.handleRequest(context, request))
          .doOnError(error -> record(client, name, invoked, false))
          .doOnSuccess(response -> record(client, name, invoked,
              response != null && response.result() instanceof CallToolResult result
                  && !Boolean.TRUE.equals(result.isError())));
    }

    private void record(Scope client, String name, Instant invoked, boolean success) {
      client.counters().ifPresent(counters -> counters.internal(name, success));
      usage.record(client.board().id(), name, client.origin(), invoked, success);
    }

    @Override
    public Mono<Void> handleNotification(McpTransportContext context, JSONRPCNotification event) {
      return handler.handleNotification(context, event);
    }
  }
}
