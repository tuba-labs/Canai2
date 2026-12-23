package org.tubalabs.canai.http.investigation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.investigation.ExchangeDbo;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationDbo;
import org.tubalabs.canai.board.investigation.InvestigationHistory;
import org.tubalabs.canai.board.investigation.InvestigationHistory.Turn;
import org.tubalabs.canai.board.investigation.TurnDbo;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.http.statistics.ReportItem;

class InvestigationStatisticsTest {
  private final Instant start = Instant.parse("2026-12-20T22:00:00Z");
  private final InvestigationDbo header = new InvestigationDbo(UUID.randomUUID(), "Planning",
      false, start, start).toBuilder().yolo(true).build();
  private final InvestigationStatistics statistics = new InvestigationStatistics(
      new TicketCostEstimator(mock(ModelPricingService.class)));

  @Test
  void excludesIdleTimeAndLocalDecisionsFromAttempts() {
    final Turn plan = turn(Kind.PLAN, 1, 10, 30);
    final Turn reject = turn(Kind.REJECT, 2, 50, 51);
    final Turn retry = turn(Kind.PLAN, 3, 90, 100);
    final ReportItem item = statistics.item(new InvestigationHistory(header, List.of(),
        List.of(plan, reject, retry)));
    assertThat(item.elapsed()).isEqualTo(100000);
    assertThat(item.active()).isEqualTo(30000);
    assertThat(item.runs()).hasSize(2);
    assertThat(item.runs().getLast().duration()).isEqualTo("10s");
  }

  @Test
  void refusesUnfinishedAttempts() {
    final Turn plan = turn(Kind.PLAN, 1, 10, 30);
    final ExchangeDbo running = plan.attempts().getFirst().toBuilder().status(Status.RUNNING)
        .completed(Optional.empty()).build();
    final InvestigationHistory history = new InvestigationHistory(header, List.of(),
        List.of(new Turn(plan.message(), List.of(running))));
    assertThatThrownBy(() -> statistics.item(history)).isInstanceOf(InvestigationConflict.class);
  }

  private Turn turn(Kind kind, int sequence, int from, int to) {
    final TurnDbo message = new TurnDbo(header.id(), UUID.randomUUID(), sequence, kind,
        start.plusSeconds(from), Optional.empty());
    final ExchangeDbo run = ExchangeDbo.builder().turnId(message.id()).id(UUID.randomUUID())
        .number(1).status(Status.COMPLETED).started(message.created())
        .completed(Optional.of(start.plusSeconds(to))).engine(Optional.empty())
        .usage(Optional.empty()).build();
    return new Turn(message, List.of(run));
  }
}
