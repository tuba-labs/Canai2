package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.prompts.contract.ResponseContract;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;

/** Local and reattached agent runs register only while their ticket worker owns execution. */
@Component
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class TestingOperations {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final CanaiRuntimeDirectory runtime;
  private final DependencyGate dependencies;
  private final GitTicketWorkspace workspace;
  private final GitMerges git;
  private final SubtaskMedia media;
  private final Map<UUID, TestingSession> sessions = new ConcurrentHashMap<>();

  interface Binding extends AutoCloseable {
    @Override
    void close();
  }

  Binding bind(TicketExecution execution, TicketPromptRequestDbo request,
      ResponseContract contract, AttemptDiagnostics attempt) {
    if (!request.usesTestingTools()) {
      return () -> {};
    }
    try {
      final Path board = boards.sourceCheckoutDirectory(execution.board());
      final TestingSession session = new TestingSession(
          new TicketMergePlan(execution, board, boards, git), settings, dependencies, workspace,
          TicketWorkspace.directory(runtime, execution.board(), execution.id()), request.type(),
          attempt, settings.loadBranches(execution.board()), contract,
          execution.ticket().type() == TicketType.SEQUENTIAL
              ? execution.store().subtasks().names(execution.id()).lines().toList() : List.of());
      if (sessions.putIfAbsent(request.id(), session) != null) {
        throw new AgentException("Implementation already attached.");
      }
      return () -> {
        synchronized (session) {
          sessions.remove(request.id(), session);
        }
      };
    } catch (final IOException e) {
      throw new AgentException("Cannot prepare testing operations.", e);
    }
  }

  /** Older relay processes send only a board and an implementation flag during discovery. */
  public boolean legacyRun(BoardBaseDbo board) {
    return sessions.values().stream().anyMatch(session -> session.execution().board().equals(board));
  }

  public Optional<String> invoke(BoardBaseDbo board, UUID exchange, Optional<String> source,
      Optional<String> target, List<String> reviewed, List<?> goalResults) {
    return withSession(board, exchange, session -> source.isEmpty() ? session.refresh()
        : session.publish(source.orElseThrow(), target.orElseThrow(), reviewed, goalResults));
  }

  public Optional<String> subtask(BoardBaseDbo board, UUID exchange, SubtaskCommand command) {
    return withSession(board, exchange, session -> {
      if (session.current().type() != TicketType.SEQUENTIAL) {
        return "BLOCKED This ticket has no ordered list.";
      }
      return session.execution().owned(() -> new SubtaskCheckpoints(session, media).apply(command));
    });
  }

  @FunctionalInterface
  private interface Action {
    String apply(TestingSession session) throws IOException;
  }

  private Optional<String> withSession(BoardBaseDbo board, UUID exchange, Action action) {
    final TestingSession session = sessions.get(exchange);
    if (session == null || !board.equals(session.execution().board())) {
      return Optional.empty();
    }
    synchronized (session) {
      if (session != sessions.get(exchange)) {
        return Optional.empty();
      }
      try {
        return Optional.of(action.apply(session));
      } catch (final IOException e) {
        return Optional.of("BLOCKED Check board settings and source checkout access.");
      } catch (final RuntimeException e) {
        return Optional.of("BLOCKED " + RepositoryStep.PUBLICATION_FAILED
            .diagnostic(session.attempt(), e, Optional.empty()).observed());
      }
    }
  }
}
