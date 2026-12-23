package org.tubalabs.canai.app.ticket.edit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Operation;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.HarnessThread;

@Component
@RequiredArgsConstructor
class EditCalls {
  private final HarnessRegistry harnesses;
  private final HarnessRunManager runs;
  private final BoardBaseService boards;

  String ask(BoardBaseDbo board, EngineChoice engine, Path directory, String prompt,
      Optional<UUID> investigator) throws IOException {
    if (Thread.currentThread().isInterrupted()) {
      throw new AgentException("Draft editing stopped.");
    }
    final Harness harness = harnesses.find(engine.harness()).filter(Harness::enabled)
        .orElseThrow(() -> new AgentException("Editing engine unavailable."));
    Files.createDirectory(directory);
    final Path workspace = investigator.isPresent() ? boards.sourceCheckoutDirectory(board)
        : Files.createDirectory(directory.resolve("empty"));
    final HarnessRequest request = new HarnessRequest(engine, prompt, workspace, directory)
        .toBuilder().thread(investigator.map(id -> new HarnessThread(id, true)))
        .operation(investigator.isEmpty() && harness.supportsTextOnly()
            ? Operation.TEXT_ONLY : Operation.PROMPT).build();
    final HarnessRun run = runs.isolated(harness, request, board,
        investigator.isPresent() ? "TICKET_EDIT_REVIEW" : "TICKET_EDIT");
    final HarnessResult result = runs.awaitConversation(harness, run, () -> {}, ignored -> {});
    if (investigator.isPresent() && (result.threadId().isEmpty()
        || result.threadId().equals(investigator))) {
      throw new AgentException("Expected an independent investigator fork.");
    }
    return result.response();
  }
}
