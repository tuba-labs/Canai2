package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStatelessServerTransport;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.http.LocalRequest;
import org.tubalabs.canai.integration.ai.McpEndpoint;

@RestController
final class BoardMcpController {
  private static final String SCOPE = "boardMcpScope";
  private final BoardMcpAccess access;
  private final Map<BoardBaseDbo, Endpoint> endpoints = new ConcurrentHashMap<>();
  private final BiFunction<HttpServletStatelessServerTransport, BoardBaseDbo,
      McpStatelessSyncServer> tools;

  @Autowired
  BoardMcpController(BoardMcpAccess access, BoardTools tools) {
    this(access, tools::server);
  }

  BoardMcpController(BoardMcpAccess access, BiFunction<HttpServletStatelessServerTransport,
      BoardBaseDbo, McpStatelessSyncServer> tools) {
    this.access = access;
    this.tools = tools;
  }

  @PostMapping(McpEndpoint.BOARD_PATH + "{boardId}")
  void serve(@PathVariable String boardId, HttpServletRequest request, HttpServletResponse response)
      throws IOException, ServletException {
    final Optional<Scope> scope = LocalRequest.direct(request)
        ? access.authorize(boardId, request.getHeader("Authorization")) : Optional.empty();
    response.setHeader("Cache-Control", "no-store");
    if (scope.isEmpty()) {
      response.setStatus(401);
      return;
    }
    final Scope authenticated = scope.orElseThrow();
    request.setAttribute(SCOPE, authenticated);
    endpoints.computeIfAbsent(authenticated.board(), this::create)
        .transport().service(request, response);
  }

  static Optional<Scope> scope(McpTransportContext context) {
    return context.get(SCOPE) instanceof Scope scope ? Optional.of(scope) : Optional.empty();
  }

  private Endpoint create(BoardBaseDbo board) {
    final HttpServletStatelessServerTransport transport = HttpServletStatelessServerTransport
        .builder().messageEndpoint(McpEndpoint.BOARD_PATH + board.id()).maxRequestSize(65536)
        .contextExtractor(request ->
            McpTransportContext.create(Map.of(SCOPE, request.getAttribute(SCOPE))))
        .build();
    return new Endpoint(transport, tools.apply(transport, board));
  }

  @PreDestroy
  void close() {
    endpoints.values().forEach(endpoint -> endpoint.server().close());
  }

  private record Endpoint(HttpServletStatelessServerTransport transport,
                          McpStatelessSyncServer server) {
  }
}
