package org.tubalabs.canai.board.ticket.persistence.prompts;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketBlocker.Kind;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptService;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Checks historical evidence under the caller's ticket lock, independently of the current step. */
public record TicketExchangeOrigins(TicketPromptService prompts) {
  public Optional<TicketPromptExchange> interview(TicketInputDbo round) {
    return round.originatingExchange()
        .filter(id -> round.id().equals(
            TicketInputDbo.roundId(round.ticketId(), round.sequence(), id)))
        .flatMap(id -> prompts.exchange(round.ticketId(), id))
        .filter(exchange -> round.step().filter(step ->
            FilePromptRequests.matchesStep(exchange.request().type(), step)).isPresent())
        .filter(exchange -> exchange.response()
            .filter(TicketPromptExchange.Response::successfullyCalled).isPresent())
        .filter(exchange -> {
          final UUID id = exchange.request().id();
          return prompts.invalidReply(round.ticketId(), id).isEmpty()
              && prompts.workFailure(round.ticketId(), id).isEmpty();
        });
  }

  public Optional<TicketPromptExchange> failure(TicketId ticket, TicketBlocker blocker) {
    return prompts.exchange(ticket, blocker.reference())
        .filter(exchange -> matchesFailure(exchange, blocker.kind()));
  }

  private boolean matchesFailure(TicketPromptExchange exchange, Kind kind) {
    final TicketId ticket = exchange.request().ticketId();
    final UUID id = exchange.request().id();
    final PromptType type = exchange.request().type();
    final Optional<TicketDiagnosticDbo> diagnostic = prompts.diagnostic(ticket, id);
    if (kind == Kind.INTERVIEW || exchange.response().isEmpty() || diagnostic.filter(item ->
        !FilePromptRequests.matchesStep(type, item.stage())).isPresent()) {
      return false;
    }
    final boolean invoked = exchange.response().orElseThrow().successfullyCalled();
    if (!invoked && exchange.request().correctionOf().isEmpty()) {
      return kind == Kind.EXECUTION_ERROR;
    }
    if (type == PromptType.CANCEL) {
      // Cleanup retries replace the cancellation's exchange but retain each diagnostic.
      final Origin expected = kind == Kind.INVALID_REPLY ? Origin.VALIDATION : Origin.AGENT;
      return diagnostic.filter(item -> item.origin() == expected).isPresent();
    }
    return kind == Kind.INVALID_REPLY ? prompts.invalidReply(ticket, id).isPresent()
        : prompts.workFailure(ticket, id).isPresent();
  }
}
