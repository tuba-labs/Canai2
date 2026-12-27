package org.tubalabs.canai.http.ticket;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.board.data.TicketRunEstimate;
import org.tubalabs.canai.app.board.data.TicketUsage;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.history.WorkflowHistory;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Request;
import org.tubalabs.canai.board.ticket.prompts.TicketRetryDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo;
import org.tubalabs.canai.http.TicketCost;
import org.tubalabs.canai.integration.ai.TokenCharges;

record TicketAiHistory(List<ExchangeView> rows, TicketUsage totals, String cost) {
  static TicketAiHistory read(TicketGitRepoStorage store, TicketId id, TicketCostEstimator prices,
      Optional<UUID> running) {
    final List<TicketRunEstimate> runs = prices.estimateRuns(store.prompts().history(id));
    final List<TicketTransitionDbo> changes = store.history().transitions(id);
    final TicketMetadata ticket = store.metadata(id);
    final WorkflowHistory workflow = new WorkflowHistory(ticket.responseVersion(), changes);
    final Map<UUID, TicketMergeDbo> merges = TicketGitHistory.read(store, ticket, workflow)
        .exchanges();
    final List<TicketCancellationDbo> cancellations = store.cancellations().history(id);
    final List<TicketRepairDbo> repairs = store.repairs().history(id);
    final List<ExchangeView> rows = new ArrayList<>();
    Optional<TicketRetryDbo> pending = Optional.empty();
    for (final TicketRunEstimate run : runs) {
      final TicketPromptExchange exchange = run.exchange();
      final Request request = exchange.request();
      final Optional<TicketRetryDbo> retry = store.retry(id, request.id());
      final Optional<TicketRetryDbo> previous = pending
          .filter(queue -> matches(queue, request, changes));
      final Optional<TicketCancellationDbo> cancellation = cancellations.stream()
          .filter(job -> job.exchange().filter(request.id()::equals).isPresent()).findFirst();
      final ExchangeOutcome outcome = running.filter(request.id()::equals).isPresent()
          ? new ExchangeOutcome("In progress", null, null)
          : ExchangeOutcome.read(store.prompts(), exchange, cancellation);
      rows.add(new ExchangeView(exchange, outcome, ExchangeCost.from(run), merges.get(request.id()),
          previous.map(TicketRetryDbo::id).orElse(null), retry.orElse(null),
          repairs.stream().filter(item -> item.id().equals(request.id())).findFirst().orElse(null)));
      if (retry.isPresent() || previous.isPresent()) {
        pending = retry;
      }
    }
    final TicketUsage totals = TicketUsage.summarize(runs);
    return new TicketAiHistory(List.copyOf(rows), totals,
        totals.usd().map(TokenCharges::total).map(TicketCost::total).orElse("Unknown"));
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
