package org.tubalabs.canai.app.prompts;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.tools.RepositoryFiles;

/** A fresh design turn with no checkout, board connection or conversation history. */
@Service
@RequiredArgsConstructor
public class TextOnlyDesign {
  private final BoardSettingsManager settings;
  private final BoardPromptManager prompts;
  private final HarnessRegistry harnesses;
  private final CanaiRuntimeDirectory runtime;
  private final HarnessRunManager runs;

  PromptReply run(BoardBaseDbo board, PromptType type, PromptInput input) throws IOException {
    if (type.operation() != HarnessRequest.Operation.TEXT_ONLY) {
      throw new IllegalArgumentException("Expected a text-only prompt.");
    }
    final RenderedPrompt prompt = prompts.forBoard(board).render(type, input);
    return prompt.validateReply(ask(board, type.name(), prompt.text()));
  }

  public String reviewInstructions(BoardBaseDbo board, String text) throws IOException {
    if (settings.knowledgeDisabled(board)) {
      throw new IllegalArgumentException("Knowledge is disabled.");
    }
    return ask(board, "INSTRUCTION_COMPATIBILITY", text);
  }

  private String ask(BoardBaseDbo board, String purpose, String text) throws IOException {
    final EngineChoice choice = settings.loadTicketDefaults(board).suggestedDesignEngine()
        .orElseThrow(() -> new AgentException("Choose a design engine."));
    final Harness harness = harnesses.find(choice.harness()).filter(Harness::enabled)
        .filter(Harness::supportsTextOnly)
        .orElseThrow(() -> new AgentException("A text-only design harness is required."));
    final Path directory = runtime.runs().resolve(purpose.toLowerCase(Locale.ROOT)
        .replace('_', '-')).resolve(UUID.randomUUID().toString());
    new RepositoryFiles(runtime.path()).createDirectories(directory);
    final Path workspace = Files.createDirectory(directory.resolve("empty"));
    final HarnessRequest request = new HarnessRequest(choice, text, workspace, directory)
        .toBuilder().operation(HarnessRequest.Operation.TEXT_ONLY).build();
    final HarnessRun run = runs.isolated(harness, request, board, purpose);
    try {
      return HarnessRun.await(run, harness.runTimeout()).response();
    } catch (final AgentException e) {
      runs.cancel(run);
      throw e;
    }
  }
}
