package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStatelessServerTransport;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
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
import org.tubalabs.canai.app.investigation.ProposalSession;
import org.tubalabs.canai.http.LocalRequest;
import org.tubalabs.canai.integration.ai.McpEndpoint;

@RestController
final class BoardMcpController {
  static final String SCOPE = "boardMcpScope";
  private final BoardMcpAccess access;
  private final Map<Client, Endpoint> endpoints = new ConcurrentHashMap<>();
  private final BiFunction<HttpServletStatelessServerTransport, Client,
      McpStatelessSyncServer> tools;

  @Autowired
  BoardMcpController(BoardMcpAccess access, BoardTools tools, ProposalTools proposals) {
    this.access = access;
    this.tools = (transport, client) -> client.downloadsOnly()
        ? BoardTools.server(transport,
            List.of(proposals.download(client.board()), proposals.media(client.board())),
            (board, name, origin, at, success) -> {})
        : tools.server(transport, client.board());
  }

  BoardMcpController(BoardMcpAccess access, BiFunction<HttpServletStatelessServerTransport,
      BoardBaseDbo, McpStatelessSyncServer> tools) {
    this.access = access;
    this.tools = (transport, client) -> {
      if (client.downloadsOnly()) {
        throw new IllegalArgumentException("Private chat is unavailable on the agent listener.");
      }
      return tools.apply(transport, client.board());
    };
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
    // A private credential must never reach a server with board tools, even by direct call.
    final Client client = new Client(authenticated.board(),
        authenticated.proposals().filter(ProposalSession::downloadsOnly).isPresent());
    endpoints.computeIfAbsent(client, this::create)
        .transport().service(request, response);
  }

  static Optional<Scope> scope(McpTransportContext context) {
    return context.get(SCOPE) instanceof Scope scope ? Optional.of(scope) : Optional.empty();
  }

  private Endpoint create(Client client) {
    final HttpServletStatelessServerTransport transport = HttpServletStatelessServerTransport
        .builder().messageEndpoint(McpEndpoint.BOARD_PATH + client.board().id())
        .maxRequestSize(65536)
        .contextExtractor(request ->
            McpTransportContext.create(Map.of(SCOPE, request.getAttribute(SCOPE))))
        .build();
    return new Endpoint(transport, tools.apply(transport, client));
  }

  private record Client(BoardBaseDbo board, boolean downloadsOnly) {
  }

  @PreDestroy
  void close() {
    endpoints.values().forEach(endpoint -> endpoint.server().close());
  }

  private record Endpoint(HttpServletStatelessServerTransport transport,
                          McpStatelessSyncServer server) {
  }
}
