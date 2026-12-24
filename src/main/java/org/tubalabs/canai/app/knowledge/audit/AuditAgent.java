package org.tubalabs.canai.app.knowledge.audit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding;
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

@Component
@RequiredArgsConstructor
final class AuditAgent {
  private final BoardPromptManager prompts;
  private final HarnessRegistry harnesses;
  private final HarnessRunManager runs;
  private final BoardSettingsManager settings;

  EngineChoice engine(BoardBaseDbo board) throws IOException {
    return settings.loadTicketDefaults(board).suggestedInvestigationEngine()
        .filter(choice -> harnesses.find(choice.harness()).filter(Harness::enabled).isPresent())
        .orElseThrow(() -> new IllegalArgumentException("Choose an enabled investigation engine."));
  }

  List<AuditFinding> review(BoardBaseDbo board, AuditRunDbo report, EngineChoice choice,
      Path workspace, List<UUID> ids) throws IOException {
    final Harness harness = harnesses.find(choice.harness()).filter(Harness::enabled)
        .orElseThrow(() -> new AgentException("The investigation engine is unavailable."));
    final String entries = "Testing commit " + report.source() + "\nAssigned IDs " + ids;
    final RenderedPrompt prompt = prompts.forBoard(board).render(PromptType.KNOWLEDGE_AUDIT,
        new PromptInput.Audit(entries, report.factLimit()));
    final Path directory = Files.createDirectory(workspace.resolveSibling(UUID.randomUUID()
        .toString()));
    final HarnessRequest request = new HarnessRequest(choice, prompt.text(), workspace, directory,
        HarnessRequest.Access.READ_ONLY);
    final HarnessRun run = runs.isolated(harness, request, board, PromptType.KNOWLEDGE_AUDIT);
    try {
      final String reply = HarnessRun.await(run, harness.runTimeout()).response();
      return ((PromptReply.Audit) prompt.validateReply(reply)).findings();
    } catch (final AgentException e) {
      runs.cancel(run);
      throw e;
    }
  }
}
