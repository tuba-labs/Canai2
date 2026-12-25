package org.tubalabs.canai.http.ticket;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptService;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;

record ExchangeOutcome(String label, String failure, TicketDiagnosticDbo diagnostic) {
  static ExchangeOutcome read(TicketPromptService prompts, TicketPromptExchange exchange,
      Optional<TicketCancellationDbo> cleanup) {
    final TicketId ticket = exchange.request().ticketId();
    final UUID id = exchange.request().id();
    try {
      if (exchange.response().filter(TicketPromptExchange.Response::paused).isPresent()) {
        return new ExchangeOutcome("Paused", null, null);
      }
      final TicketDiagnosticDbo evidence = prompts.diagnostic(ticket, id).orElse(null);
      final Optional<TicketInvalidReplyDbo> invalid = prompts.invalidReply(ticket, id);
      if (invalid.isPresent()) {
        return new ExchangeOutcome("Invalid reply", invalid.orElseThrow().reason(), evidence);
      }
      final Optional<TicketWorkFailureDbo> work = prompts.workFailure(ticket, id);
      if (work.isPresent()) {
        final TicketWorkFailureDbo failure = work.orElseThrow();
        return new ExchangeOutcome("Failed · " + failure.kind(), failure.explanation(), evidence);
      }
      if (cleanup.filter(TicketCancellationDbo::failed).isPresent()) {
        final TicketCancellationDbo job = cleanup.orElseThrow();
        return new ExchangeOutcome(job.state() == State.INVALID_REPLY ? "Invalid reply" : "Failed",
            job.explanation(), evidence);
      }
      if (evidence != null && evidence.origin() == Origin.VALIDATION) {
        return new ExchangeOutcome("Invalid reply", null, evidence);
      }
      final String label = exchange.response().map(response ->
          response.successfullyCalled() && evidence == null ? "Reply received" : "Failed")
          .orElse("No response");
      return new ExchangeOutcome(label, null, evidence);
    } catch (final TicketDataException e) {
      return new ExchangeOutcome("Unknown", "Failure details unavailable. See Problems.", null);
    }
  }
}
