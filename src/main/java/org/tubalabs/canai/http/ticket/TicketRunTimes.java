package org.tubalabs.canai.http.ticket;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Sum timed attempts only. Human feedback and time waiting in the queue are excluded. */
record TicketRunTimes(TimingBreakdown total, List<TimingBreakdown> runs, int sampled) {
  static Optional<TicketRunTimes> from(List<TicketPromptExchange> history) {
    final List<TimingBreakdown> runs = new ArrayList<>();
    long elapsed = 0;
    long tests = 0;
    long commands = 0;
    long model = 0;
    int sampled = 0;
    for (final TicketPromptExchange exchange : history) {
      final Optional<RunTiming> timing = exchange.response()
          .flatMap(TicketPromptExchange.Response::timing);
      if (timing.isEmpty()) {
        continue;
      }
      final RunTiming run = timing.orElseThrow();
      final String suffix = exchange.response().orElseThrow().successfullyCalled()
          ? "" : " · Failed";
      runs.add(TimingBreakdown.of(label(exchange.request().type()) + suffix, run));
      elapsed += run.elapsedMs();
      tests += run.testMs();
      commands += run.commandMs();
      if (run.modelMs().isPresent()) {
        model += run.modelMs().getAsLong();
        sampled++;
      }
    }
    if (runs.isEmpty()) {
      return Optional.empty();
    }
    final RunTiming total = new RunTiming(elapsed, tests, commands,
        sampled == 0 ? OptionalLong.empty() : OptionalLong.of(model), OptionalLong.empty());
    return Optional.of(new TicketRunTimes(TimingBreakdown.of("Total", total),
        List.copyOf(runs), sampled));
  }

  private static String label(PromptType type) {
    final String name = type.name().replace('_', ' ').toLowerCase(Locale.ROOT);
    return Character.toUpperCase(name.charAt(0)) + name.substring(1);
  }
}
