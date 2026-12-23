package org.tubalabs.canai.board.ticket.cancellation;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

public interface TicketCancellationService {
  List<TicketCancellationDbo> history(TicketId ticket);

  Optional<TicketCancellationDbo> current(TicketId ticket);

  default void request(TicketId ticket, long version, UUID blocker, String user) {
    request(ticket, version, blocker, user, "");
  }

  void request(TicketId ticket, long version, UUID blocker, String user, String comment);

  default void retry(TicketId ticket, long version, UUID exchange) {
    retry(ticket, version, exchange, "");
  }

  void retry(TicketId ticket, long version, UUID exchange, String confirmation);

  /** Archive after checking testing. Queue a separate revert for the last published merge. */
  void archive(TicketCancellationDbo job, Optional<String> published);

  Optional<TicketPromptRequestDbo> claim(TicketCancellationDbo queued, EngineChoice engine,
      RenderedPrompt prompt);

  void complete(TicketPromptRequestDbo request, PromptReply.Cancellation reply);

  default void fail(TicketPromptRequestDbo request, TicketCancellationDbo.State state,
      String explanation) {
    fail(request, state, explanation, Optional.empty());
  }

  void fail(TicketPromptRequestDbo request, TicketCancellationDbo.State state,
      String explanation, Optional<TicketDiagnosticDbo> diagnostic);
}
