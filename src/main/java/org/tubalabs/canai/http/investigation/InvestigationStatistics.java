package org.tubalabs.canai.http.investigation;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.board.investigation.ExchangeDbo;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationHistory;
import org.tubalabs.canai.board.investigation.TurnDbo;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.http.statistics.ReportItem;
import org.tubalabs.canai.http.statistics.ReportRun;
import org.tubalabs.canai.integration.ai.TokenCharges;

@RequiredArgsConstructor
final class InvestigationStatistics {
  private final TicketCostEstimator estimator;

  ReportItem item(InvestigationHistory history) {
    // Rejecting a YOLO plan is a local decision with no harness invocation.
    final List<ReportRun> runs = history.turns().stream()
        .filter(turn -> turn.message().kind() != Kind.REJECT)
        .flatMap(turn -> turn.attempts().stream().map(attempt -> run(turn.message(), attempt)))
        .toList();
    final OffsetDateTime created = history.header().created().atOffset(ZoneOffset.UTC);
    final OffsetDateTime end = runs.stream().map(run -> run.completed().orElseThrow())
        .max(OffsetDateTime::compareTo).orElse(created);
    final long elapsed = Math.max(0, Duration.between(created, end).toMillis());
    final long active = runs.stream().mapToLong(ReportRun::elapsed).sum();
    return new ReportItem(history.header().id().toString(), history.header().title(),
        history.categories(), runs, elapsed, active, created, Optional.of(end));
  }

  private ReportRun run(TurnDbo turn, ExchangeDbo attempt) {
    if (attempt.status() == ExchangeDbo.Status.RUNNING || attempt.completed().isEmpty()) {
      throw new InvestigationConflict("Wait for the investigation to finish.");
    }
    final Optional<TokenCharges> cost = attempt.usage().flatMap(tokens ->
        attempt.engine().flatMap(engine -> estimator.estimate(engine, Optional.empty(), tokens))
            .map(price -> price.rates().breakdown(tokens)));
    final String status = switch (attempt.status()) {
      case FAILED -> " · Failed";
      case STOPPED -> " · Stopped";
      default -> "";
    };
    final String label = stage(turn) + " · Turn " + turn.sequence() + " · Attempt "
        + attempt.number() + status;
    return new ReportRun(label, attempt.started().atOffset(ZoneOffset.UTC), attempt.usage(),
        cost, cost.isPresent(), Optional.empty(),
        attempt.completed().map(time -> time.atOffset(ZoneOffset.UTC)));
  }

  private static String stage(TurnDbo turn) {
    return switch (turn.kind()) {
      case CHAT -> turn.interview().isPresent() ? "Interview" : "Chat";
      case SINGLE -> "Single ticket";
      case BREAKDOWN -> "Ticket breakdown";
      case COMPACT -> "Context compaction";
      case PLAN -> "YOLO plan";
      case EXECUTE -> "YOLO execution";
      case REJECT -> throw new IllegalArgumentException("Plan rejection has no run.");
    };
  }
}
