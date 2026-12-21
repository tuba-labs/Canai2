package org.tubalabs.canai.board.ticket.prompts;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

public interface TicketPromptService {
  TicketPromptRequestDbo create(TicketId ticket, PromptType type, EngineChoice requestedEngine,
      String message, Optional<String> contextRevision);

  Optional<TicketPromptRequestDbo> find(TicketId ticket, UUID exchange);

  Optional<TicketPromptExchange> exchange(TicketId ticket, UUID exchange);

  List<TicketPromptExchange> history(TicketId ticket);

  default void recordInvalidReply(TicketInvalidReplyDbo failure) {
    recordInvalidReply(failure, Optional.empty());
  }

  void recordInvalidReply(TicketInvalidReplyDbo failure,
      Optional<TicketDiagnosticDbo> diagnostic);

  Optional<TicketDiagnosticDbo> diagnostic(TicketId ticket, UUID exchange);

  Optional<TicketInvalidReplyDbo> currentInvalidReply(TicketId ticket);

  Optional<TicketInvalidReplyDbo> invalidReply(TicketId ticket, UUID exchange);

  Optional<TicketPromptExchange> currentExecutionFailure(TicketId ticket);

  Optional<TicketWorkFailureDbo> workFailure(TicketId ticket, UUID exchange);
}
