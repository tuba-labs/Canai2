package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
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
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Dream;

@Component
@RequiredArgsConstructor
final class DreamAgent {
  private final BoardSettingsManager settings;
  private final BoardPromptManager prompts;
  private final HarnessRegistry harnesses;
  private final CanaiRuntimeDirectory runtime;
  private final HarnessRunManager runs;

  Dream examine(BoardBaseDbo board, DreamScope scope) throws IOException {
    final EngineChoice engine = settings.loadTicketDefaults(board).suggestedInvestigationEngine()
        .orElseThrow(() -> new AgentException("Choose an investigation engine."));
    final Harness harness = harnesses.find(engine.harness()).filter(Harness::enabled)
        .filter(Harness::supportsBoardMcp)
        .orElseThrow(() -> new AgentException("Dreaming requires board tools."));
    final RenderedPrompt prompt = prompts.forBoard(board).render(PromptType.DREAMING,
        new PromptInput.Dream(scope.prompt()));
    final Path directory = runtime.runs().resolve(board.id()).resolve("dreaming")
        .resolve(scope.id().toString());
    final HarnessRequest request = new HarnessRequest(engine, prompt.text(), scope.source(),
        directory, HarnessRequest.Access.READ_ONLY);
    final HarnessRun run = runs.start(harness, request, board,
        Optional.of(scope.catalog().revision()));
    final String text;
    try {
      text = HarnessRun.await(run, harness.runTimeout()).response();
    } catch (final AgentException e) {
      runs.cancel(run);
      run.completion().handle((value, failure) -> null).toCompletableFuture().join();
      throw e;
    }
    return (Dream) prompt.validateReply(text);
  }
}
