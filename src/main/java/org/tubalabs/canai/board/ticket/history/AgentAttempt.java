package org.tubalabs.canai.board.ticket.history;

import static java.util.stream.Collectors.groupingBy;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Request;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Response;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;

/** Join independent interval records once, including failed and resumed exchanges. */
public record AgentAttempt(int number, int iteration, WorkStage stage, Request request,
                           Optional<RunMeasurement> measurement) {
  public static List<AgentAttempt> collect(List<TicketPromptExchange> history,
      List<TicketActivityDbo> activities, WorkflowHistory workflow,
      Function<UUID, Optional<RunMeasurement>> live) {
    final Map<UUID, List<TicketActivityDbo>> saved = activities.stream()
        .collect(groupingBy(TicketActivityDbo::exchange));
    final List<AgentAttempt> attempts = new ArrayList<>();
    final Set<UUID> seen = new HashSet<>();
    int number = 0;
    for (final TicketPromptExchange exchange : history) {
      number++;
      final Request request = exchange.request();
      if (!WorkStage.counts(request.type()) || !seen.add(request.id())) {
        continue;
      }
      final WorkStage stage = WorkStage.of(request.type());
      final List<TicketActivityDbo> rows = saved.getOrDefault(request.id(), List.of());
      final int iteration = rows.isEmpty() ? workflow.iteration(request.timestamp())
          : rows.getFirst().iteration();
      final List<ActivityInterval> intervals = rows.stream()
          .filter(row -> row.stage() == stage && row.iteration() == iteration
              && row.ticketId().equals(request.ticketId()))
          .map(TicketActivityDbo::interval).distinct()
          .sorted(Comparator.comparingLong(ActivityInterval::startMs)).toList();
      final Optional<RunMeasurement> measurement = exchange.response().isPresent()
          ? exchange.response().flatMap(Response::timing)
              .map(timing -> new RunMeasurement(timing, intervals))
          : live.apply(request.id());
      attempts.add(new AgentAttempt(number, iteration, stage, request, measurement));
    }
    return List.copyOf(attempts);
  }
}
