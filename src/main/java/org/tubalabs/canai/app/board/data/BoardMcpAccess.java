package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.net.URI;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.web.context.WebServerInitializedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jmx.export.annotation.ManagedOperation;
import org.springframework.jmx.export.annotation.ManagedResource;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.ai.McpEndpoint;

@Component
@RequiredArgsConstructor
@ManagedResource(objectName = "org.tubalabs.canai:type=BoardMcp")
public class BoardMcpAccess {
  private final BoardBaseService boards;
  private final ResourceLeaseManager leases;
  private final Map<String, Scope> tokens = new ConcurrentHashMap<>();
  private final SecureRandom random = new SecureRandom();
  private volatile int port;

  @EventListener
  public void listening(WebServerInitializedEvent event) {
    port = event.getWebServer().getPort();
  }

  public Optional<McpConnection> connect(BoardBaseDbo board, Optional<String> revision) {
    return connect(board, revision, Origin.MANAGED, Optional.empty());
  }

  public Optional<McpConnection> connectWrite(BoardBaseDbo board, Optional<String> revision,
      UUID exchange, Duration timeout) {
    return connect(board, revision, Origin.MANAGED,
        Optional.of(new ManagedWrite(exchange, timeout)));
  }

  private Optional<McpConnection> connect(BoardBaseDbo board, Optional<String> revision,
      Origin origin, Optional<ManagedWrite> write) {
    if (port == 0) {
      return Optional.empty();
    }
    final URI url = URI.create("http://127.0.0.1:" + port + McpEndpoint.BOARD_PATH + board.id());
    final Instant now = Instant.now();
    tokens.values().removeIf(scope -> !scope.expires().isAfter(now));
    final byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    final String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    final Instant expires = now.plusSeconds(7200);
    final Optional<Run> run = write.map(attempt ->
        leases.open(board.id(), attempt.exchange(), attempt.timeout(), expires));
    tokens.put(token, new Scope(board, revision, expires, origin, run));
    return Optional.of(new McpConnection(url, token, write.map(ManagedWrite::timeout),
        () -> run.map(Run::waits).orElseGet(List::of), () -> {
          run.ifPresent(Run::close);
          tokens.remove(token);
        }));
  }

  @ManagedOperation(description = "Issue a short-lived local read-only board credential")
  public String issue(String boardId) throws IOException {
    return connect(boards.find(boardId).orElseThrow(), Optional.empty(), Origin.INDEPENDENT,
        Optional.empty()).orElseThrow().token();
  }

  public Optional<Scope> authorize(String id, String authorization) throws IOException {
    if (authorization == null || !authorization.startsWith("Bearer ")) {
      return Optional.empty();
    }
    final Scope scope = tokens.get(authorization.substring(7));
    if (scope == null || !scope.board().id().equals(id)
        || !scope.expires().isAfter(Instant.now())
        || boards.find(id).filter(scope.board()::equals).isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(scope);
  }

  private record ManagedWrite(UUID exchange, Duration timeout) {
  }

  public enum Origin {
    MANAGED, INDEPENDENT
  }

  public record Scope(BoardBaseDbo board, Optional<String> revision, Instant expires,
                      Origin origin, Optional<Run> run) {
  }
}
