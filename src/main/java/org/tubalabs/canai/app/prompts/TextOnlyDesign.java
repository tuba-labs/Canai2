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
class TextOnlyDesign {
  private final BoardSettingsManager settings;
  private final BoardPromptManager prompts;
  private final HarnessRegistry harnesses;
  private final CanaiRuntimeDirectory runtime;
  private final HarnessRunManager runs;

  PromptReply run(BoardBaseDbo board, PromptType type, PromptInput input) throws IOException {
    if (type.operation() != HarnessRequest.Operation.TEXT_ONLY) {
      throw new IllegalArgumentException("Expected a text-only prompt.");
    }
    final EngineChoice choice = settings.loadTicketDefaults(board).suggestedDesignEngine()
        .orElseThrow(() -> new AgentException("Choose a design engine."));
    final Harness harness = harnesses.find(choice.harness()).filter(Harness::enabled)
        .filter(Harness::supportsTextOnly)
        .orElseThrow(() -> new AgentException("A text-only design harness is required."));
    final RenderedPrompt prompt = prompts.forBoard(board).render(type, input);
    final Path directory = runtime.runs().resolve(type.name().toLowerCase(Locale.ROOT)
        .replace('_', '-')).resolve(UUID.randomUUID().toString());
    new RepositoryFiles(runtime.path()).createDirectories(directory);
    final Path workspace = Files.createDirectory(directory.resolve("empty"));
    final HarnessRequest request = new HarnessRequest(choice, prompt.text(), workspace, directory)
        .toBuilder().operation(type.operation()).build();
    final HarnessRun run = runs.isolated(harness, request, board, type);
    try {
      return prompt.validateReply(HarnessRun.await(run, harness.runTimeout()).response());
    } catch (final AgentException e) {
      runs.cancel(run);
      throw e;
    }
  }
}
