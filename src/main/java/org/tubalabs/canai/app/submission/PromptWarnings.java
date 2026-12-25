package org.tubalabs.canai.app.submission;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.agent.AgentObservation;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.usage.Attempt;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRun;

@Component
@RequiredArgsConstructor
@Slf4j
public final class PromptWarnings {
  private final CanaiRuntimeDirectory runtime;
  private final BoardSettingsManager settings;
  private final BoardMemoryManager memories;

  public void submitted(BoardBaseDbo board, Attempt attempt, HarnessRequest request,
      HarnessRun run) {
    try {
      if (run instanceof AgentObservation agent && agent.launchFailed()) {
        return;
      }
      final int delivered = request.repositoryFork().isPresent()
          && run instanceof AgentObservation agent ? agent.repositoryBytes()
          : request.counters().repositoryBytes();
      final SubmissionSize size = SubmissionSize.measure(request, delivered);
      final int limit = settings.context(board).warningBytes();
      if (size.total() <= limit) {
        return;
      }
      final boolean local = attempt.work().startsWith("YOLO")
          || attempt.work().equals("Private work");
      final UUID conversation = Optional.ofNullable(request.conversation()).orElse(attempt.id());
      final String subject = local ? "Private conversation " + conversation
          : attempt.ticket().map(TicketId::value).orElse("Conversation " + conversation);
      final PromptWarningDbo warning = size.warning(subject,
          local ? "Private work" : attempt.work(),
          limit, request.prompt(), local ? empty() : snapshot(board),
          local ? List.of() : memories.displayCategories(board).orElse(attempt.categories()));
      save(board, warning);
    } catch (final IOException | RuntimeException unavailable) {
      log.warn("Prompt measurement unavailable for board {}", board.id());
    }
  }

  private KnowledgeSnapshot snapshot(BoardBaseDbo board) {
    try {
      return memories.disabled(board) ? empty() : memories.current(board).snapshot();
    } catch (final IOException | RuntimeException unavailable) {
      return empty();
    }
  }

  private static KnowledgeSnapshot empty() {
    return new KnowledgeSnapshot(Map.of(), Map.of());
  }

  private WarningStore store(BoardBaseDbo board) {
    final UUID key = UUID.nameUUIDFromBytes((board.id() + "\n" + board.gitPath())
        .getBytes(StandardCharsets.UTF_8));
    return new WarningStore(runtime, key.toString());
  }

  public synchronized List<PromptWarningDbo> list(BoardBaseDbo board) throws IOException {
    return store(board).list();
  }

  public synchronized void ignore(BoardBaseDbo board, PromptWarningDbo warning) throws IOException {
    save(board, warning.toBuilder().ignored(true).build());
  }

  private synchronized void save(BoardBaseDbo board, PromptWarningDbo warning) throws IOException {
    store(board).save(warning);
  }
}
