package org.tubalabs.canai.http.ticket.statistics;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.data.TicketRunEstimate;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.history.AgentAttempt;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.history.WorkflowHistory;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Request;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Response;
import org.tubalabs.canai.http.statistics.ReportItem;
import org.tubalabs.canai.http.statistics.SelectionReport;
import org.tubalabs.canai.http.ticket.statistics.StatisticsHierarchy.Row;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

class TicketStatisticsTest {
  private static final TicketId ID = new TicketId("CA-261220-ABC234");
  private static final OffsetDateTime START = OffsetDateTime.parse("2026-12-20T10:00Z");
  private static final EngineChoice ENGINE = new EngineChoice("codex", null, null);

  private static TicketDbo ticket(int iteration) {
    return new TicketDbo(ID, 5, "Export", "", TicketPriority.MEDIUM, TicketStatus.RUNNING,
        Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING), ENGINE, ENGINE, false, START,
        Optional.empty(), iteration, "");
  }

  private static TicketTimeDbo event(int version, int seconds, Phase phase) {
    return new TicketTimeDbo(ID, UUID.randomUUID(), version, START.plusSeconds(seconds), phase);
  }

  private static Request request(int second) {
    return new Request(ID, UUID.randomUUID(), PromptType.IMPLEMENTATION, ENGINE,
        START.plusSeconds(second), Optional.empty());
  }

  private static TicketPromptExchange completed(int second, Optional<TokenUsage> usage) {
    return completed(second, PromptType.IMPLEMENTATION, usage);
  }

  private static TicketPromptExchange completed(int second, PromptType type,
      Optional<TokenUsage> usage) {
    final Request request = new Request(ID, UUID.randomUUID(), type, ENGINE,
        START.plusSeconds(second), Optional.empty());
    final RunTiming time = new RunTiming(10000, 3000, 1000, OptionalLong.of(3000),
        OptionalLong.of(9000), OptionalLong.of(1000));
    return new TicketPromptExchange(request, Optional.of(new Response(ID, request.id(), true,
        request.timestamp().plusSeconds(10), Optional.empty(), usage, Optional.empty(),
        Optional.of(time), Optional.empty())));
  }

  @Test
  void usesTheCurrentHandoffAndFallsBackToRecordedTiming() {
    final List<TicketTransitionDbo> changes = List.of(arrival(2, 15), arrival(4, 90));
    assertThat(WorkflowHistory.currentTestEntry(changes, () -> {
      throw new AssertionError("A recorded transition needs no timing lookup");
    })).contains(START.plusSeconds(90));
    final TicketTimeDbo entry = event(4, 90, Phase.MANUAL_TEST);
    assertThat(WorkflowHistory.currentTestEntry(List.of(), () -> List.of(entry)))
        .contains(START.plusSeconds(90));
    assertThat(WorkflowHistory.currentTestEntry(List.of(),
        () -> List.of(entry, event(5, 100, Phase.WORKING)))).isEmpty();
    assertThat(WorkflowHistory.currentTestEntry(List.of(), List::of)).isEmpty();
  }

  @Test
  void reportDatesUseUtcAndRequireAllHandoffsForAnEndDate() {
    final OffsetDateTime created = OffsetDateTime.parse("2026-12-20T01:00+02:00");
    final ReportItem known = new ReportItem(ID.value(), "Test", List.of(),
        List.of(), 0, 0, created, Optional.of(created.plusHours(2)));
    final ReportItem missing = new ReportItem(ID.value(), "Legacy", List.of(),
        List.of(), 0, 0, START, Optional.empty());
    final LocalDate date = LocalDate.of(2026, 12, 19);
    assertThat(SelectionReport.Period.from(List.of(known)))
        .isEqualTo(new SelectionReport.Period(date, Optional.of(date.plusDays(1))));
    assertThat(SelectionReport.Period.from(List.of(known, missing)).lastActivity())
        .isEmpty();
  }

  @Test
  void partitionsInterruptionsAndQueuesAndStopsActiveTimeAtManualTest() {
    final List<TicketTimeDbo> events = List.of(event(1, 0, Phase.READY),
        event(2, 10, Phase.WORKING), event(2, 30, Phase.NEEDS_INPUT),
        event(3, 90, Phase.QUEUED), event(4, 95, Phase.WORKING),
        event(5, 110, Phase.MERGE_QUEUE), event(5, 130, Phase.WORKING),
        event(6, 140, Phase.MANUAL_TEST));
    final List<TicketTransitionDbo> changes = List.of(new TicketTransitionDbo(ID, UUID.randomUUID(),
        5, START.plusSeconds(110), TicketStatus.RUNNING,
        Optional.of(TicketStatus.RUNNING.substate().MERGING), Optional.empty()),
        arrival(6, 140));
    final TicketStatistics view = new TicketStatistics.History(ticket(1), events, changes,
        new WorkflowHistory(1, changes), List.of(), Optional.empty(), START.plusSeconds(150))
        .summarize(List.of());
    assertThat(view.active()).isEqualTo(80000);
    assertThat(view.hint()).contains("2m 20s");
    assertThat(view.total().duration()).isEqualTo("2m 30s");
    assertThat(view.rows()).extracting(row -> row.item().label()).containsExactly(
        "Waiting in To do", "Workflow overhead", "Human input", "Worker queue",
        "Workflow overhead", "Merge queue", "Merge execution", "Ready for RC");
    assertThat(view.rows()).extracting(Row::duration)
        .containsExactly("10s", "20s", "1m 0s", "5s", "15s", "20s", "10s", "10s");
  }

  @Test
  void clipsOverlapsGroupsRetriesAndKeepsPendingUsageSeparateFromZero() {
    final List<TicketTimeDbo> events = List.of(event(1, 0, Phase.WORKING),
        event(2, 16, Phase.MANUAL_TEST), event(3, 20, Phase.WORKING));
    final List<TicketTransitionDbo> changes = List.of(arrival(2, 16));
    final WorkflowHistory workflow = new WorkflowHistory(1, changes);
    final Request live = request(21);
    final List<TicketPromptExchange> history = List.of(completed(0, Optional.of(TokenUsage.ZERO)),
        completed(6, Optional.empty()), new TicketPromptExchange(live, Optional.empty()));
    final RunTiming timing = new RunTiming(4000, 1000, 0, OptionalLong.empty(),
        OptionalLong.empty());
    final List<AgentAttempt> attempts = AgentAttempt.collect(history, List.of(), workflow,
        id -> Optional.of(new RunMeasurement(timing, List.of())));
    final TicketStatistics view = new TicketStatistics.History(ticket(1), events, changes,
        workflow, attempts, Optional.of(live.id()), START.plusSeconds(25))
        .summarize(history.stream().map(run -> new TicketRunEstimate(run, Optional.empty()))
            .toList());
    assertThat(view.total().total()).isEqualTo(25000);
    assertThat(view.active()).isEqualTo(21000);
    assertThat(view.rows()).filteredOn(row -> row.item().children().isEmpty())
        .extracting(row -> row.item().ms()).containsExactly(
            1000L, 3000L, 2000L, 1000L, 3000L, 6000L, 4000L, 1000L, 1000L, 3000L);
    assertThat(view.rows()).filteredOn(Row::open).extracting(row -> row.item().label())
        .containsExactly("Iteration 2");
    assertThat(view.rows()).filteredOn(row -> row.item().run())
        .extracting(row -> row.usage().cells().getFirst().text()).containsExactly("0", "N/A", "…");
    assertThat(view.total().usage().cells().getFirst().text()).isEqualTo("0+");
    assertThat(view.total().usage().cells().getFirst().title()).contains("Run 2", "Run 3");
    assertThat(view.rows()).filteredOn(row -> row.item().live()).extracting(Row::share)
        .containsExactly("20%", "16%", "12%");
    assertThat(view.rows().get(1).item().label()).isEqualTo("Implementation");
    assertThat(view.rows().get(1).duration()).isEqualTo("16s");
  }

  @Test
  void timeFiltersIncludeWorkAcrossBoardColumns() {
    final List<TicketTransitionDbo> changes = List.of(
        new TicketTransitionDbo(ID, UUID.randomUUID(), 1, START, TicketStatus.TODO,
            Optional.empty(), Optional.empty()),
        new TicketTransitionDbo(ID, UUID.randomUUID(), 3, START.plusSeconds(20),
            TicketStatus.RUNNING, ticket(1).ticketSubState(), Optional.empty()),
        arrival(5, 60));
    final List<TicketTimeDbo> events = List.of(event(1, 0, Phase.READY),
        event(2, 5, Phase.WORKING), event(2, 15, Phase.PAUSED), event(3, 20, Phase.WORKING),
        event(3, 30, Phase.NEEDS_INPUT), event(4, 40, Phase.PAUSED),
        event(4, 50, Phase.QUEUED), event(5, 60, Phase.MANUAL_TEST));
    final Optional<TokenUsage> usage = Optional.of(new TokenUsage(30, OptionalLong.of(10), 5));
    final StatisticsTable table = new TicketStatistics.History(ticket(1), events, changes,
        new WorkflowHistory(1, changes), List.of(), Optional.empty(), START.plusSeconds(100))
        .summarize(List.of(new TicketRunEstimate(completed(5, usage), Optional.empty()),
            new TicketRunEstimate(completed(20, usage), Optional.empty()))).table();
    assertThat(table.totals()).extracting(StatisticsTable.Entry::views)
        .containsExactly("all", "implementation", "without");
    assertThat(table.totals()).extracting(entry -> entry.row().share())
        .containsExactly("100%", "20%", "60%");
    assertThat(table.totals()).extracting(entry -> entry.row().usage().cells().getFirst().text())
        .containsExactly("40", "40", "40");
    assertThat(table.rows()).filteredOn(entry -> entry.views().contains("without"))
        .extracting(entry -> entry.row().item().label())
        .contains("Waiting in To do", "Human input", "Paused", "Worker queue", "Running tests")
        .doesNotContain("Ready for RC");
  }

  @Test
  void filtersRetryGapsAndManualTestsWithoutChangingTheElapsedDenominator() {
    final List<TicketTimeDbo> events = List.of(event(1, 0, Phase.WORKING),
        event(2, 35, Phase.MANUAL_TEST), event(3, 50, Phase.WORKING),
        event(4, 60, Phase.MANUAL_TEST));
    final List<TicketTransitionDbo> changes = List.of(arrival(2, 35),
        new TicketTransitionDbo(ID, UUID.randomUUID(), 3, START.plusSeconds(50),
            TicketStatus.RUNNING, ticket(2).ticketSubState(), Optional.empty()), arrival(4, 60));
    final Optional<TokenUsage> usage = Optional.of(new TokenUsage(30, OptionalLong.of(10), 5));
    final List<TicketPromptExchange> history = List.of(completed(0, PromptType.DESIGN, usage),
        completed(10, usage), completed(25, PromptType.IMPLEMENTATION_RESUME, usage),
        completed(50, PromptType.IMPLEMENTATION, usage));
    final StatisticsTable table = new TicketStatistics.History(ticket(2), events, changes,
        new WorkflowHistory(2, changes), List.of(), Optional.empty(), START.plusSeconds(100))
        .summarize(history.stream().map(run -> new TicketRunEstimate(run, Optional.empty()))
            .toList()).table();
    assertThat(table.totals()).extracting(entry -> entry.row().share())
        .containsExactly("100%", "30%", "45%");
    assertThat(table.totals()).extracting(entry -> entry.row().item().live())
        .containsExactly(true, false, false);
    assertThat(table.totals()).extracting(entry -> entry.row().usage().cells().getFirst().text())
        .containsExactly("80", "60", "80");
    assertThat(table.rows()).filteredOn(entry -> entry.views().equals("implementation"))
        .extracting(entry -> entry.row().duration()).containsExactly("20s", "20s", "10s");
    assertThat(table.rows()).filteredOn(entry -> entry.views().equals("without"))
        .extracting(entry -> entry.row().duration()).containsExactly("35s", "25s", "10s");
    assertThat(table.rows()).filteredOn(entry -> entry.views().startsWith("all implementation"))
        .extracting(entry -> entry.row().item().label())
        .contains("Run 2", "Run 3", "Implementation", "Running tests", "Resource wait")
        .doesNotContain("Design", "Ready for RC", "Workflow overhead");
  }

  @Test
  void historicalMeasurementsWithoutEventsHaveOneStageAndNoInventedCounters() {
    final TicketPromptExchange exchange = completed(5, Optional.empty());
    final TicketStatistics view = new TicketStatistics.History(ticket(0), List.of(), List.of(),
        new WorkflowHistory(0, List.of()), List.of(), Optional.empty(), START.plusSeconds(2000))
        .summarize(List.of(new TicketRunEstimate(exchange, Optional.empty())));
    assertThat(view.rows()).filteredOn(row -> row.depth() == 0)
        .extracting(row -> row.item().label())
        .containsExactly("Workflow overhead", "Implementation", "Workflow overhead");
    assertThat(view.rows().get(1).share()).isEqualTo("<1%");
    assertThat(view.rows().get(1).usage().cost().text()).isEqualTo("N/A");
    assertThat(view.rows().get(2).usage().cost().text()).isEqualTo("—");
    assertThat(view.activeTime()).isEqualTo("N/A");
    assertThat(view.total().total()).isEqualTo(2000000);
  }

  private static TicketTransitionDbo arrival(int version, int second) {
    return new TicketTransitionDbo(ID, UUID.randomUUID(), version, START.plusSeconds(second),
        TicketStatus.TEST, Optional.empty(), Optional.empty());
  }
}
