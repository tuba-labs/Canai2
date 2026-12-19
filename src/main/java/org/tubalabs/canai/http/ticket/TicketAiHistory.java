package org.tubalabs.canai.http.ticket;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.board.data.TicketCostEstimator.Estimate;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Request;
import org.tubalabs.canai.board.ticket.prompts.TicketRetryDbo;
import org.tubalabs.canai.http.TicketCost;

record TicketAiHistory(List<ExchangeView> rows, Estimate totals, String cost) {
  static TicketAiHistory read(TicketGitRepoStorage store, TicketId id, TicketCostEstimator prices) {
    final List<TicketPromptExchange> history = store.prompts().history(id);
    final List<TicketTransitionDbo> changes = store.history().transitions(id);
    final List<TicketCancellationDbo> cancellations = store.cancellations().history(id);
    final List<ExchangeView> rows = new ArrayList<>();
    Optional<TicketRetryDbo> pending = Optional.empty();
    for (final TicketPromptExchange exchange : history) {
      final Request request = exchange.request();
      final Optional<TicketRetryDbo> retry = store.retry(id, request.id());
      final Optional<TicketRetryDbo> previous = pending
          .filter(queue -> matches(queue, request, changes));
      final Optional<TicketCancellationDbo> cancellation = cancellations.stream()
          .filter(job -> job.exchange().filter(request.id()::equals).isPresent()).findFirst();
      final ExchangeOutcome outcome = ExchangeOutcome.read(store.prompts(), exchange, cancellation);
      rows.add(new ExchangeView(exchange, outcome, ExchangeCost.from(exchange, prices),
          previous.map(TicketRetryDbo::id).orElse(null), retry.orElse(null)));
      if (retry.isPresent() || previous.isPresent()) {
        pending = retry;
      }
    }
    final Estimate totals = prices.estimate(history);
    return new TicketAiHistory(List.copyOf(rows), totals,
        totals.usd().map(TicketCost::total).orElse("Unknown"));
  }

  // A retry can resume the failed step. A resume alone is not evidence of a retry.
  private static boolean matches(TicketRetryDbo queue, Request next,
      List<TicketTransitionDbo> changes) {
    return !next.timestamp().isBefore(queue.queuedAt())
        && next.type().name().replace("_RESUME", "")
            .equals(queue.operation().name().replace("_RESUME", ""))
        && changes.stream().noneMatch(change -> change.ticketVersion() > queue.ticketVersion()
            && change.entered().isBefore(next.timestamp()));
  }
}
