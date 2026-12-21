package org.tubalabs.canai.app.prompts;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.function.SingletonSupplier;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.prompts.BoardPromptService;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate.Origin;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplates;
import org.tubalabs.canai.tools.CanaiDirectory;

@Service
@RequiredArgsConstructor
public final class BoardPromptManager {
  private final BoardBaseService boards;
  private final AppPromptService app;
  private final BoardTicketManager tickets;
  private final BoardMemoryManager memories;
  private final BoardSettingsManager settings;
  private final PromptCatalog catalog;
  private final PromptContracts contracts;
  private final HarnessRegistry harnesses;

  public BoardPromptService forBoard(BoardBaseDbo board) throws IOException {
    final Path checkout = boards.checkoutDirectory(board);
    final PromptTemplates templates = new PromptTemplates(catalog, checkout,
        checkout.resolve(CanaiDirectory.NAME).resolve("prompts"), Origin.BOARD, app::get);
    return new BoardPromptService(templates, catalog, contracts, harnesses,
        () -> tickets.forBoard(board), SingletonSupplier.of(() -> memoryCatalog(board)),
        () -> settings.boardOverrides(board), Clock.systemUTC(),
        () -> memories.current(board));
  }

  /** Validates a persisted reply during workflow recovery. */
  public PromptReply validateSaved(TicketPromptRequestDbo request, String response) {
    return restore(request).validateReply(response);
  }

  public RenderedPrompt restore(TicketPromptRequestDbo request) {
    return new RenderedPrompt(request.type(), request.message(), contracts.forSavedWorkflow(
        catalog.definition(request.type()).reply(), request.message()));
  }

  public PromptReply validateSaved(PromptType type, String response) {
    return contracts.forRequest(catalog.definition(type).reply(), List.of(), List.of())
        .validate(response);
  }

  private MemoryService memoryCatalog(BoardBaseDbo board) {
    try {
      return memories.forBoard(board);
    } catch (final IOException e) {
      throw new UncheckedIOException("Cannot load the knowledge catalog for " + board.id(), e);
    }
  }
}
