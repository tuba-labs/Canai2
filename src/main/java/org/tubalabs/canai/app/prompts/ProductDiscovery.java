package org.tubalabs.canai.app.prompts;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.usage.Attempt;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.memories.ProductScope;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Products;
import org.tubalabs.canai.tools.RepositoryFiles;

@Service
@RequiredArgsConstructor
public class ProductDiscovery {
  private final BoardMemoryManager memories;
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final BoardPromptManager prompts;
  private final HarnessRegistry harnesses;
  private final HarnessRunManager runs;
  private final CanaiRuntimeDirectory runtime;
  private final RestartAdmission admission;
  private final Set<Selection> active = ConcurrentHashMap.newKeySet();

  public int discover(BoardBaseDbo board, String name, UUID id) throws IOException {
    memories.requireEnabled(board);
    final Selection selection = new Selection(board.id(), id);
    if (!active.add(selection)) {
      throw new Busy();
    }
    try (final RestartAdmission.Permit permit = admission.interactive(
        RestartAdmission.Operation.CATEGORY_DISCOVERY, board)) {
      final MemorySuggestionService queue = memories.suggestionsForBoard(board);
      final ProductScope scope = queue.scope(name, id);
      final Products reply = investigate(board, scope);
      memories.requireEnabled(board);
      return queue.propose(scope, reply.findings());
    } finally {
      active.remove(selection);
    }
  }

  private Products investigate(BoardBaseDbo board, ProductScope scope) throws IOException {
    final EngineChoice choice = settings.loadTicketDefaults(board).suggestedInvestigationEngine()
        .orElseThrow(() -> new AgentException("Choose an investigation engine."));
    final Harness harness = harnesses.find(choice.harness()).filter(Harness::enabled)
        .orElseThrow(() -> new AgentException("Investigation engine unavailable."));
    final PromptType type = PromptType.PRODUCT_DISCOVERY;
    final RenderedPrompt prompt = prompts.forBoard(board).render(type,
        new PromptInput.Discovery(new ObjectMapper().writeValueAsString(scope)));
    final UUID run = UUID.randomUUID();
    final Path directory = runtime.runs().resolve("product-discovery").resolve(run.toString());
    new RepositoryFiles(runtime.path()).createDirectories(directory);
    final HarnessRequest request = new HarnessRequest(choice, prompt.text(),
        boards.sourceCheckoutDirectory(board), directory, HarnessRequest.Access.READ_ONLY);
    final Attempt attempt = Attempt.interactive(board.id(), run, choice, type.name(),
        List.of(scope.name()));
    final HarnessResult result = runs.converse(board, harness, request, () -> {}, ignored -> {},
        Optional.empty(), attempt);
    return (Products) prompt.validateReply(result.response());
  }

  private record Selection(String board, UUID category) {
  }

  public static final class Busy extends IllegalStateException {
  }
}
