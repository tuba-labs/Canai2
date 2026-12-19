package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServer.StatelessSyncSpecification;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStatelessServerTransport;
import io.modelcontextprotocol.spec.McpSchema.ServerCapabilities;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.integration.ai.McpEndpoint;

@RestController
@RequiredArgsConstructor
final class BoardMcpController {
  private static final String SCOPE = "boardMcpScope";
  private final BoardMcpAccess access;
  private final List<BoardToolSet> tools;
  private final Map<BoardBaseDbo, Endpoint> endpoints = new ConcurrentHashMap<>();

  @PostMapping(McpEndpoint.BOARD_PATH + "{boardId}")
  void serve(@PathVariable String boardId, HttpServletRequest request, HttpServletResponse response)
      throws IOException, ServletException {
    final Optional<Scope> scope = local(request)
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

  private static boolean local(HttpServletRequest request) {
    final String host = request.getHeader("Host");
    final String origin = request.getHeader("Origin");
    final String port = ":" + request.getLocalPort();
    return Set.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1").contains(request.getRemoteAddr())
        && host != null && Set.of("127.0.0.1" + port, "localhost" + port, "[::1]" + port)
            .contains(host.toLowerCase(Locale.ROOT))
        && (origin == null || origin.equals("http://" + host))
        && Collections.list(request.getHeaderNames()).stream().noneMatch(name ->
            name.equalsIgnoreCase("Forwarded")
                || name.toLowerCase(Locale.ROOT).startsWith("x-forwarded-"));
  }

  private Endpoint create(BoardBaseDbo board) {
    final HttpServletStatelessServerTransport transport = HttpServletStatelessServerTransport
        .builder().messageEndpoint(McpEndpoint.BOARD_PATH + board.id()).maxRequestSize(65536)
        .contextExtractor(request ->
            McpTransportContext.create(Map.of(SCOPE, request.getAttribute(SCOPE))))
        .build();
    // This servlet already blocks for the result. Keep long waits off the SDK's shared pool
    // so queued acquisitions cannot starve the release that would unblock them.
    final StatelessSyncSpecification spec = McpServer.sync(transport)
        .immediateExecution(true)
        .capabilities(ServerCapabilities.builder().tools(false).build());
    tools.forEach(tool -> tool.register(spec, board));
    return new Endpoint(transport, spec.build());
  }

  @PreDestroy
  void close() {
    endpoints.values().forEach(endpoint -> endpoint.server().close());
  }

  private record Endpoint(HttpServletStatelessServerTransport transport,
                          McpStatelessSyncServer server) {
  }
}
