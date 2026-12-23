package org.tubalabs.canai.http.ticket.statistics;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.tubalabs.canai.app.board.data.TicketRunEstimate;
import org.tubalabs.canai.board.ticket.history.AgentAttempt;
import org.tubalabs.canai.board.ticket.history.WorkStage;
import org.tubalabs.canai.board.ticket.history.WorkflowHistory;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Request;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Response;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

record StatisticsRun(TicketRunEstimate estimate, AgentAttempt attempt, boolean pending) {
  static StatisticsRun of(TicketRunEstimate estimate, int number, WorkflowHistory workflow,
      Optional<AgentAttempt> recorded, boolean live) {
    final Request request = estimate.exchange().request();
    final AgentAttempt attempt = recorded.orElseGet(() -> new AgentAttempt(number,
        workflow.iteration(request.timestamp()), WorkStage.of(request.type()), request,
        estimate.exchange().response().flatMap(Response::timing)
            .map(time -> new RunMeasurement(time, List.of()))));
    return new StatisticsRun(estimate, attempt, live && estimate.exchange().response().isEmpty());
  }

  String stage() {
    return stage(attempt.request().type());
  }

  static String stage(PromptType type) {
    return switch (type) {
      case TICKET_CLASSIFICATION -> "Classification";
      case TEST_FEATURE -> "Test feature";
      case IMPLEMENTATION, IMPLEMENTATION_RESUME, MICRO_IMPLEMENTATION -> "Implementation";
      case MERGE, MERGE_RESUME -> "Merge execution";
      case REVERT, REVERT_RESUME -> "Revert";
      case MAINTENANCE_VERIFY -> "Review";
      default -> {
        final String name = type.name().replace('_', ' ').toLowerCase(Locale.ROOT);
        yield Character.toUpperCase(name.charAt(0)) + name.substring(1);
      }
    };
  }

  boolean empty() {
    return !pending && attempt.measurement().filter(m -> m.timing().elapsedMs() == 0).isPresent()
        && estimate.exchange().response().flatMap(Response::tokenUse).isEmpty();
  }

  String name() {
    return "Run " + attempt.number() + " (" + stage() + ")";
  }

  String suffix() {
    return estimate.exchange().response().filter(response -> !response.successfullyCalled())
        .map(response -> " · Failed").orElse("");
  }

  long start() {
    return millis(attempt.request().timestamp());
  }

  long duration(long end) {
    return attempt.measurement().map(value -> value.timing().elapsedMs())
        .orElseGet(() -> Math.max(0, estimate.exchange().response()
            .map(response -> millis(response.timestamp())).orElse(pending ? end : start())
            - start()));
  }

  static long millis(OffsetDateTime time) {
    return time.toInstant().toEpochMilli();
  }
}
