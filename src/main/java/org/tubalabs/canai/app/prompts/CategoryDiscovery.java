package org.tubalabs.canai.app.prompts;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.categories.CategoryReview;
import org.tubalabs.canai.board.categories.CategoryScan;
import org.tubalabs.canai.board.memories.CategoryConsolidation;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Discovery;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Shared manual and Dreaming entry point. The only output is a queue for human review. */
@Service
@RequiredArgsConstructor
public class CategoryDiscovery {
  private final BoardSettingsManager settings;
  private final BoardPromptManager prompts;
  private final HarnessRegistry harnesses;
  private final CanaiRuntimeDirectory runtime;
  private final HarnessRunManager runs;
  private final BoardMemoryManager memories;
  private final BoardTicketManager tickets;
  private final RestartAdmission admission;

  public int discover(BoardBaseDbo board) throws IOException {
    try (final RestartAdmission.Permit permit = admission.interactive(
        RestartAdmission.Operation.CATEGORY_DISCOVERY)) {
      final CategoryConsolidation queue = new CategoryConsolidation(tickets.forBoard(board),
          memories.forBoard(board));
      final CategoryScan scan = queue.scan();
      if (scan.categories().size() < 2) {
        return 0;
      }
      final Discovery reply = compare(board, scan);
      final List<CategoryReview> suggestions = new ArrayList<>();
      for (final Discovery.Equivalent item : reply.proposals()) {
        suggestions.add(scan.propose(item.recommended(), item.other(), item.reason()));
      }
      return queue.suggest(suggestions);
    }
  }

  private Discovery compare(BoardBaseDbo board, CategoryScan scan) throws IOException {
    final EngineChoice choice = settings.loadTicketDefaults(board).suggestedDesignEngine()
        .orElseThrow(() -> new AgentException("Choose a design engine."));
    final Harness harness = harnesses.find(choice.harness()).filter(Harness::enabled)
        .filter(Harness::supportsTextOnly)
        .orElseThrow(() -> new AgentException("A text-only design harness is required."));
    final RenderedPrompt prompt = prompts.forBoard(board).render(PromptType.CATEGORY_DISCOVERY,
        new PromptInput.Discovery(scan.promptEvidence()));
    final Path directory = runtime.runs().resolve("category-discovery")
        .resolve(UUID.randomUUID().toString());
    new RepositoryFiles(runtime.path()).createDirectories(directory);
    final Path workspace = Files.createDirectory(directory.resolve("empty"));
    final HarnessRequest request = new HarnessRequest(choice, prompt.text(), workspace, directory)
        .toBuilder().operation(PromptType.CATEGORY_DISCOVERY.operation()).build();
    final HarnessRun run = runs.isolated(harness, request, board,
        PromptType.CATEGORY_DISCOVERY);
    try {
      final String reply = HarnessRun.await(run, harness.runTimeout()).response();
      return (Discovery) prompt.validateReply(reply);
    } catch (final AgentException e) {
      runs.cancel(run);
      throw e;
    }
  }
}
