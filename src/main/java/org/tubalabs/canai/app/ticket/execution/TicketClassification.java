package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.memories.CategoryAliases;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptService;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer.Span;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@Component
@RequiredArgsConstructor
@Slf4j
class TicketClassification {
  private final BoardMemoryManager memories;
  private final BoardSettingsManager settings;
  private final BoardPromptManager prompts;
  private final TicketHarnessRunner runner;

  void consider(TicketExecution execution, TicketDbo ticket, boolean implementation) {
    if (!ticket.type().implementation() || ticket.health().isPresent()) {
      return;
    }
    try {
      final MemoryService catalog;
      final RenderedPrompt prompt;
      final CategoryAliases identities;
      final Optional<TicketPromptRequestDbo> request;
      try (final Span ignored = execution.timer().measure(Phase.PROMPT)) {
        catalog = memories.forBoard(execution.board());
        final List<String> names;
        synchronized (catalog) {
          names = catalog.listCategories();
          identities = catalog.aliases();
        }
        if (names.isEmpty()) {
          return;
        }
        prompt = prompts.forBoard(execution.board()).render(
            PromptType.TICKET_CLASSIFICATION,
            new PromptInput.Classification(ticket.id(), implementation, names));
        final Optional<EngineChoice> engine = settings.loadTicketDefaults(execution.board())
            .suggestedClassificationEngine().filter(choice -> choice.harness() != null);
        if (engine.isEmpty()) {
          return;
        }
        request = execution.owned(() ->
            begin(execution, ticket, prompt, engine.orElseThrow()));
      }
      if (request.isPresent()) {
        final TicketPromptResponseDbo response = runner.classify(execution, request.orElseThrow());
        final List<String> selected = selected(prompt, response);
        execution.owned(() -> {
          synchronized (catalog) {
            final List<String> current = catalog.listCategories();
            execution.store().recordClassification(ticket.version(), response,
                catalog.aliases().selection(identities.references(selected)).stream()
                    .filter(current::contains).toList());
          }
          return null;
        });
      }
    } catch (final IOException | RuntimeException e) {
      TicketExecution.checkInterrupted();
      log.warn("Could not categorize ticket {}. Continuing with existing categories.",
          ticket.id(), e);
    }
  }

  private static Optional<TicketPromptRequestDbo> begin(TicketExecution execution, TicketDbo ticket,
      RenderedPrompt prompt, EngineChoice engine) {
    final TicketPromptService history = execution.store().prompts();
    // The exact prompt includes the catalog but no ages, step names or current selections.
    // A saved request reserves this input even if interrupted before a reply was recorded.
    if (execution.ticket().version() != ticket.version() || history.history(ticket.id()).stream()
        .map(exchange -> exchange.request()).filter(request -> request.type() == prompt.type())
        .flatMap(request -> history.find(ticket.id(), request.id()).stream())
        .anyMatch(request -> request.message().equals(prompt.text()))) {
      return Optional.empty();
    }
    return Optional.of(history.create(ticket.id(), prompt.type(), engine, prompt.text(),
        Optional.empty()));
  }

  private static List<String> selected(RenderedPrompt prompt, TicketPromptResponseDbo response) {
    try {
      return ((PromptReply.Classification) prompt.validateReply(response.message())).categories();
    } catch (final InvalidPromptReplyException e) {
      log.warn("Ignoring invalid classification for ticket {}", response.ticketId());
      return List.of();
    }
  }
}
