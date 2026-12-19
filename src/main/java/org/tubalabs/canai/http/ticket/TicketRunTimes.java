package org.tubalabs.canai.http.ticket;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import org.tubalabs.canai.app.board.data.TicketRunEstimate;
import org.tubalabs.canai.app.board.data.TicketUsage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Response;
import org.tubalabs.canai.http.TokenBreakdown;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Every exchange contributes its own telemetry. Only timed attempts contribute to elapsed time. */
record TicketRunTimes(Summary total, List<Summary> runs, int timed, int sampled) {
  static Optional<TicketRunTimes> from(List<TicketRunEstimate> history) {
    if (history.isEmpty()) {
      return Optional.empty();
    }
    final List<Summary> runs = new ArrayList<>();
    long elapsed = 0;
    long tests = 0;
    long commands = 0;
    long model = 0;
    int timed = 0;
    int sampled = 0;
    OptionalLong waiting = OptionalLong.empty();
    for (final TicketRunEstimate attempt : history) {
      final TicketPromptExchange exchange = attempt.exchange();
      final Optional<RunTiming> timing = exchange.response().flatMap(Response::timing);
      runs.add(new Summary(label(exchange), timing.map(TimingBreakdown::of).orElse(null),
          TokenBreakdown.from(TicketUsage.summarize(List.of(attempt)))));
      if (timing.isEmpty()) {
        continue;
      }
      timed++;
      final RunTiming run = timing.orElseThrow();
      elapsed += run.elapsedMs();
      tests += run.testMs();
      commands += run.commandMs();
      if (run.resourceWaitMs().isPresent()) {
        waiting = OptionalLong.of(waiting.orElse(0) + run.resourceWaitMs().getAsLong());
      }
      if (run.modelMs().isPresent()) {
        model += run.modelMs().getAsLong();
        sampled++;
      }
    }
    final TimingBreakdown timing = timed == 0 ? null : TimingBreakdown.of(new RunTiming(
        elapsed, tests, commands, sampled == 0 ? OptionalLong.empty() : OptionalLong.of(model),
        OptionalLong.empty(), waiting));
    final Summary total = runs.size() == 1 ? runs.getFirst()
        : new Summary("Total", timing, TokenBreakdown.from(TicketUsage.summarize(history)));
    return Optional.of(new TicketRunTimes(total, List.copyOf(runs), timed, sampled));
  }

  static String label(PromptType type) {
    final String name = type.name().replace('_', ' ').toLowerCase(Locale.ROOT);
    return Character.toUpperCase(name.charAt(0)) + name.substring(1);
  }

  private static String label(TicketPromptExchange exchange) {
    final String suffix = exchange.response()
        .map(response -> response.successfullyCalled() ? "" : " · Failed")
        .orElse(" · No response");
    return label(exchange.request().type()) + suffix;
  }

  record Summary(String label, TimingBreakdown timing, TokenBreakdown usage) {
  }
}
