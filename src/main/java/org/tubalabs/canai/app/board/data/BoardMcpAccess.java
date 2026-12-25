package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Path;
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
import org.tubalabs.canai.app.board.registration.BoardLookup;
import org.tubalabs.canai.app.investigation.CreationSession;
import org.tubalabs.canai.app.investigation.ProposalSession;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.usage.tests.TestTimingSession;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.ai.McpEndpoint;
import org.tubalabs.canai.integration.ai.RunCounters;

@Component
@RequiredArgsConstructor
@ManagedResource(objectName = "org.tubalabs.canai:type=BoardMcp")
public class BoardMcpAccess {
  private final BoardLookup boards;
  private final ResourceLeaseManager leases;
  private final RestartAdmission admission;
  private final ExternalMcpCredentials external = new ExternalMcpCredentials();
  private final Map<String, Scope> tokens = new ConcurrentHashMap<>();
  private final SecureRandom random = new SecureRandom();
  private volatile int port;

  @EventListener
  public void listening(WebServerInitializedEvent event) {
    listening(event.getWebServer().getPort());
  }

  public void listening(int number) {
    port = number;
  }

  public Optional<McpConnection> connect(BoardBaseDbo board, Optional<String> revision) {
    return connect(board, revision, Optional.empty(), Optional.empty(), Optional.empty());
  }

  public Optional<McpConnection> propose(BoardBaseDbo board, Optional<String> revision,
      ProposalSession session) {
    return connect(board, revision, Optional.empty(), Optional.empty(), Optional.of(session));
  }

  public Optional<McpConnection> connectWrite(BoardBaseDbo board, Optional<String> revision,
      UUID exchange, Duration timeout) {
    return connectWrite(board, revision, exchange, timeout, false);
  }

  public Optional<McpConnection> connectWrite(BoardBaseDbo board, Optional<String> revision,
      UUID exchange, Duration timeout, boolean testing) {
    return connect(board, revision, Optional.of(new ManagedWrite(exchange, timeout, testing,
        Optional.empty())), Optional.empty(), Optional.empty());
  }

  public Optional<McpConnection> connectWorkspace(BoardBaseDbo board, TicketPromptRequestDbo request,
      Path workspace, Duration timeout) {
    if (!request.type().usesResourceLeases()) {
      return Optional.empty();
    }
    return connectWorkspace(board, request.contextRevision(), request.id(), workspace, timeout,
        request.usesTestingTools());
  }

  public static String registration(BoardBaseDbo board) {
    try {
      return ExternalMcpCredentials.registration(board);
    } catch (final IOException failure) {
      throw new UncheckedIOException("Cannot pin the board registration.", failure);
    }
  }

  public BoardBaseDbo registered(String id, String expected) {
    try {
      return boards.find(id).filter(board -> registration(board).equals(expected))
          .orElseThrow(() -> new IllegalStateException("Board registration changed."));
    } catch (final IOException failure) {
      throw new UncheckedIOException("Cannot resolve the board registration.", failure);
    }
  }

  public Optional<McpConnection> connectWorkspace(BoardBaseDbo board, Optional<String> revision,
      UUID exchange, Path workspace, Duration timeout, boolean testing) {
    final Optional<TestTimingSession> timings =
        Optional.of(new TestTimingSession(exchange, workspace));
    return connect(board, revision, Optional.of(new ManagedWrite(exchange, timeout, testing, timings)),
        Optional.empty(), Optional.empty());
  }

  public Optional<McpConnection> connectCreation(BoardBaseDbo board, CreationSession session) {
    if (!session.available(board)) {
      return Optional.empty();
    }
    return connect(board, Optional.empty(), Optional.empty(), Optional.of(session), Optional.empty());
  }

  private Optional<McpConnection> connect(BoardBaseDbo board, Optional<String> revision,
      Optional<ManagedWrite> write, Optional<CreationSession> creation,
      Optional<ProposalSession> proposals) {
    if (port == 0) {
      return Optional.empty();
    }
    final URI url = URI.create("http://127.0.0.1:" + port + McpEndpoint.BOARD_PATH + board.id());
    final Instant now = Instant.now();
    tokens.values().removeIf(scope -> !scope.expires().isAfter(now));
    final String token = newToken();
    final Instant expires = now.plusSeconds(7200);
    final Optional<Run> run = write.map(attempt ->
        leases.open(board.id(), attempt.exchange(), attempt.timeout(), expires));
    final McpConnection connection = new McpConnection(url, token, write.map(ManagedWrite::timeout),
        () -> run.map(Run::waits).orElseGet(List::of), () -> {
          proposals.ifPresent(ProposalSession::close);
          creation.ifPresent(CreationSession::close);
          run.ifPresent(Run::close);
          tokens.remove(token);
        });
    tokens.put(token, new Scope(board, revision, expires, Origin.MANAGED, run,
        write.filter(ManagedWrite::testing).map(ManagedWrite::exchange),
        Optional.of(connection.counters()), creation, proposals,
        write.flatMap(ManagedWrite::timings)));
    return Optional.of(connection);
  }

  private String newToken() {
    final byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  @ManagedOperation(description = "Issue a short-lived local read-only board credential")
  public String issue(String boardId) throws IOException {
    try (final RestartAdmission.Permit permit = admission.read().orElseThrow()) {
      final String token = newToken();
      external.register(token, boards.find(boardId).orElseThrow(), Instant.now().plusSeconds(7200));
      return token;
    }
  }

  public Optional<Scope> authorize(String id, String authorization) throws IOException {
    if (authorization == null || !authorization.startsWith("Bearer ")) {
      return Optional.empty();
    }
    final String token = authorization.substring(7);
    final Scope scope = tokens.get(token);
    if (scope == null) {
      return external.authorize(token, id, boards);
    }
    if (!scope.board().id().equals(id)
        || !scope.expires().isAfter(Instant.now())
        || boards.find(id).filter(scope.board()::equals).isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(scope);
  }

  @ManagedOperation
  public String exportCredentials() throws IOException {
    return external.exportGrants();
  }

  @ManagedOperation
  public void importCredentials(String encoded) throws IOException {
    external.importGrants(encoded);
  }

  private record ManagedWrite(UUID exchange, Duration timeout, boolean testing,
                              Optional<TestTimingSession> timings) {
  }

  public enum Origin {
    MANAGED, INDEPENDENT
  }

  public record Scope(BoardBaseDbo board, Optional<String> revision, Instant expires,
                      Origin origin, Optional<Run> run, Optional<UUID> implementation,
                      Optional<RunCounters> counters, Optional<CreationSession> creation,
                      Optional<ProposalSession> proposals, Optional<TestTimingSession> timings) {
    public Scope(BoardBaseDbo board, Optional<String> revision, Instant expires,
        Origin origin, Optional<Run> run, Optional<UUID> implementation,
        Optional<RunCounters> counters) {
      this(board, revision, expires, origin, run, implementation, counters, Optional.empty(),
          Optional.empty(), Optional.empty());
    }

    public Scope(BoardBaseDbo board, Optional<String> revision, Instant expires,
        Origin origin, Optional<Run> run) {
      this(board, revision, expires, origin, run, Optional.empty(), Optional.empty());
    }
  }
}
