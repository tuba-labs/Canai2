package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.usage.KnowledgeStatistics;
import org.tubalabs.canai.board.ticket.prompts.TicketKnowledgeContextDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;

@Component
@RequiredArgsConstructor
@Slf4j
final class TicketKnowledgeUsage {
  private final BoardMemoryManager memories;

  void record(TicketExecution execution, TicketPromptRequestDbo request,
      Optional<TicketPromptResponseDbo> response) {
    if (!request.type().tracksKnowledge() || request.contextRevision().isEmpty()) {
      return;
    }
    try {
      final Optional<Set<UUID>> supplied = execution.store().knowledgeContexts()
          .find(request.ticketId(), request.id()).flatMap(TicketKnowledgeContextDbo::supplied);
      if (supplied.isEmpty() || memories.disabled(execution.board())) {
        return;
      }
      final KnowledgeVersion version = memories.revision(execution.board(),
          request.contextRevision().orElseThrow());
      new KnowledgeStatistics(execution.store().checkout()).observe(version, supplied.get(),
          request, response);
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not save knowledge usage for exchange {}", request.id(), e);
    }
  }
}
