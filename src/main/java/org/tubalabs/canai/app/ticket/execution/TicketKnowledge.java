package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.board.knowledge.KnowledgeBatch;
import org.tubalabs.canai.board.knowledge.KnowledgeConflict;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketKnowledgeContextDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

/** The merge checkpoint stages a reference to the write-once response, never a second copy. */
@Component
@RequiredArgsConstructor
class TicketKnowledge {
  private final BoardMemoryManager memories;
  private final BoardPromptManager prompts;

  Optional<UUID> validate(TicketExecution execution, UUID exchange, PromptReply.Implementation work)
      throws IOException {
    if (memories.disabled(execution.board())) {
      return Optional.empty();
    }
    final KnowledgeBatch batch = batch(execution, exchange, work);
    if (batch.isEmpty()) {
      return Optional.empty();
    }
    memories.suggestionsForBoard(execution.board()).validate(batch);
    return Optional.of(exchange);
  }

  Optional<KnowledgeBatch> staged(TicketExecution execution, TicketMergeDbo merge)
      throws IOException {
    if (memories.disabled(execution.board()) || merge.knowledgeExchange().isEmpty()) {
      return Optional.empty();
    }
    final UUID exchange = merge.knowledgeExchange().orElseThrow();
    final TicketPromptRequestDbo request = execution.store().prompts()
        .find(execution.id(), exchange).orElseThrow();
    final TicketPromptResponseDbo response = execution.store().promptResponses()
        .find(execution.id(), exchange).filter(TicketPromptResponseDbo::successfullyCalled)
        .orElseThrow();
    if (!(prompts.validateSaved(request, response.message())
        instanceof PromptReply.Implementation work)) {
      throw new KnowledgeConflict("The staged exchange has no implementation result.");
    }
    final KnowledgeBatch batch = batch(execution, exchange, work);
    memories.suggestionsForBoard(execution.board()).validate(batch);
    return Optional.of(batch);
  }

  TicketDbo beginManualTest(TicketExecution execution, TicketDbo ticket,
      Optional<KnowledgeBatch> batch) throws IOException {
    if (batch.isEmpty() || memories.disabled(execution.board())) {
      return execution.store().beginManualTest(ticket);
    }
    return memories.suggestionsForBoard(execution.board()).beginManualTest(execution.store(),
        ticket, batch.orElseThrow());
  }

  private KnowledgeBatch batch(TicketExecution execution, UUID exchange,
      PromptReply.Implementation work) {
    return new KnowledgeBatch(execution.id(), exchange,
        execution.store().knowledgeContexts().find(execution.id(), exchange)
            .map(TicketKnowledgeContextDbo::revisions).orElse(Map.of()),
        work.proposedProductKnowledge(), work.lessons(), work.proposedMemories());
  }
}
