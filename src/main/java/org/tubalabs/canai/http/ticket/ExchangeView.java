package org.tubalabs.canai.http.ticket;

import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Response;
import org.tubalabs.canai.board.ticket.prompts.TicketRetryDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;

record ExchangeView(TicketPromptExchange exchange, ExchangeOutcome outcome, ExchangeCost cost,
                    TicketMergeDbo merge, UUID retryOf, TicketRetryDbo retry,
                    TicketRepairDbo repair) {
  private static final DateTimeFormatter TIME = DateTimeFormatter
      .ofPattern("uuuu-MM-dd HH:mm:ss 'UTC'", Locale.ROOT).withZone(ZoneOffset.UTC);

  public String time() {
    return TIME.format(exchange.request().timestamp());
  }

  public String step() {
    if (exchange.request().correctionOf().isPresent()) {
      return retryOf == null ? "Automatic reply correction" : "Guided reply correction";
    }
    final String name = exchange.request().type().name().replace('_', ' ').toLowerCase(Locale.ROOT);
    return Character.toUpperCase(name.charAt(0)) + name.substring(1);
  }

  public String model() {
    return exchange.response().flatMap(Response::usedEngine).map(EngineChoice::mode)
        .map(AIModel::modelName).orElseGet(() -> model(exchange.request().requestedEngine(),
            "Tool default"));
  }

  public String requested() {
    return engine(exchange.request().requestedEngine(), "Tool default");
  }

  public String actual() {
    return exchange.response().flatMap(Response::usedEngine).map(used -> engine(used, "Unknown"))
        .orElse("Unknown");
  }

  public String elapsed() {
    return exchange.response().flatMap(Response::timing)
        .map(run -> TimingBreakdown.duration(run.elapsedMs()))
        .orElseGet(() -> exchange.response().map(response ->
            Duration.between(exchange.request().timestamp(), response.timestamp()))
            .filter(duration -> !duration.isNegative())
            .map(duration -> TimingBreakdown.duration(duration.toMillis()) + " wall")
            .orElse("Unknown"));
  }

  public TimingBreakdown timing() {
    return exchange.response().flatMap(Response::timing)
        .map(TimingBreakdown::of).orElse(null);
  }

  private static String model(EngineChoice choice, String fallback) {
    return choice.mode() == null ? fallback : choice.mode().modelName();
  }

  private static String engine(EngineChoice choice, String fallback) {
    return (choice.harness() == null ? fallback : choice.harness()) + " · "
        + model(choice, fallback) + " · Reasoning effort "
        + (choice.effort() == null ? fallback : choice.effort().name());
  }
}
