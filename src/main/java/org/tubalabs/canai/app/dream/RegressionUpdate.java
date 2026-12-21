package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.usage.Attempt;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.DreamUpdate;

@Component
@RequiredArgsConstructor
final class RegressionUpdate {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final BoardPromptManager prompts;
  private final HarnessRegistry harnesses;
  private final CanaiRuntimeDirectory runtime;
  private final HarnessRunManager runs;

  DreamUpdate generate(BoardBaseDbo board, DreamRunDbo run, DreamReviewDbo decision)
      throws IOException {
    final EngineChoice choice = settings.loadTicketDefaults(board).suggestedInvestigationEngine()
        .orElseThrow(() -> new AgentException("Choose an investigation engine."));
    final Harness harness = harnesses.find(choice.harness()).filter(Harness::enabled)
        .orElseThrow(() -> new AgentException("The investigation harness is unavailable."));
    final DreamFinding finding = decision.finding();
    final String evidence = """
        Testing revision: %s
        Finding: %s
        Reason: %s
        Source: %s
        Evidence: %s

        Reviewed entry %s (title and category, summary, content)
        %s""".formatted(run.testing(), finding.summary(), finding.reason(), finding.citation(),
        finding.evidence(), decision.entry(), decision.previous());
    final PromptType type = PromptType.DREAM_UPDATE;
    final RenderedPrompt prompt = prompts.forBoard(board).render(type,
        new PromptInput.Dream(evidence));
    final UUID attempt = UUID.randomUUID();
    final Path directory = runtime.runs().resolve(board.id()).resolve("dream-update")
        .resolve(attempt.toString());
    final HarnessRequest request = new HarnessRequest(choice, prompt.text(),
        boards.sourceCheckoutDirectory(board), directory, HarnessRequest.Access.READ_ONLY);
    final HarnessResult result = runs.converse(board, harness, request, () -> {}, ignored -> {},
        Optional.of(run.knowledge()),
        Attempt.interactive(board.id(), attempt, choice, type.name(), List.of()));
    return (DreamUpdate) prompt.validateReply(result.response());
  }
}
