package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.TypeRef;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServer.StatelessSyncSpecification;
import io.modelcontextprotocol.server.McpStatelessServerHandler;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.spec.McpClientTransport;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCMessage;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCNotification;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCRequest;
import io.modelcontextprotocol.spec.McpSchema.ServerCapabilities;
import io.modelcontextprotocol.spec.McpStatelessServerTransport;
import java.util.List;
import java.util.function.Function;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import reactor.core.publisher.Mono;

/** Connect the SDK client to its stateless server without a listener or credentials. */
final class InMemoryMcp implements McpClientTransport, McpStatelessServerTransport {
  private McpStatelessServerHandler server;
  private Function<Mono<JSONRPCMessage>, Mono<JSONRPCMessage>> receive;

  McpStatelessSyncServer start(BoardToolSet tools, BoardBaseDbo board) {
    final StatelessSyncSpecification spec = McpServer.sync(this)
        .capabilities(ServerCapabilities.builder().tools(false).build());
    tools.tools(board).forEach(tool -> tool.register(spec));
    return spec.build();
  }

  McpSyncClient client() {
    final McpSyncClient client = McpClient.sync(this).build();
    client.initialize();
    return client;
  }

  @Override
  public void setMcpHandler(McpStatelessServerHandler server) {
    this.server = server;
  }

  @Override
  public Mono<Void> connect(Function<Mono<JSONRPCMessage>, Mono<JSONRPCMessage>> handler) {
    receive = handler;
    return Mono.empty();
  }

  @Override
  public Mono<Void> sendMessage(JSONRPCMessage message) {
    if (message instanceof JSONRPCRequest request) {
      return receive.apply(server.handleRequest(McpTransportContext.EMPTY, request)
          .cast(JSONRPCMessage.class)).then();
    }
    return server.handleNotification(McpTransportContext.EMPTY, (JSONRPCNotification) message);
  }

  @Override
  public <T> T unmarshalFrom(Object value, TypeRef<T> type) {
    return McpJsonDefaults.getMapper().convertValue(value, type);
  }

  @Override
  public List<String> protocolVersions() {
    return McpStatelessServerTransport.super.protocolVersions();
  }

  @Override
  public void close() {
  }

  @Override
  public Mono<Void> closeGracefully() {
    return Mono.empty();
  }
}
