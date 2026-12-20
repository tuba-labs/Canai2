package org.tubalabs.canai.http.ticket;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.history.ManualHookDbo;
import org.tubalabs.canai.board.ticket.history.ManualHookDbo.Outcome;
import org.tubalabs.canai.board.ticket.history.TicketElapsed;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.history.WorkflowHistory;

class WorkflowSummaryTest {
  private final TicketId id = new TicketId("CA-261220-ABC234");
  private final OffsetDateTime start = OffsetDateTime.parse("2026-12-20T10:00:00Z");

  @Test
  void separatesWallTimeFromActiveTimeAndProcessingFromLockAdmission() {
    final List<TicketTimeDbo> events = List.of(event(1, 0, Phase.READY), event(2, 10, Phase.WORKING),
        event(2, 30, Phase.NEEDS_INPUT), event(3, 90, Phase.QUEUED), event(4, 95, Phase.WORKING),
        event(5, 110, Phase.MERGE_QUEUE), event(5, 130, Phase.WORKING),
        event(6, 140, Phase.MANUAL_TEST));
    final WorkflowHistory workflow = new WorkflowHistory(1, List.of(
        transition(2, 10, TicketStatus.RUNNING.substate().IMPLEMENTING),
        transition(5, 110, TicketStatus.RUNNING.substate().MERGING), transition(6, 140, null)));
    final TicketElapsed elapsed = TicketElapsed.measure(events, start.plusHours(5), List.of())
        .orElseThrow();
    final WorkflowSummary view = WorkflowSummary.from(elapsed, workflow);
    assertThat(elapsed.totalMs()).isEqualTo(80000);
    assertThat(view.wall()).isEqualTo("2m 20s");
    assertThat(view.initial()).isEqualTo("10s");
    assertThat(view.worker()).isEqualTo("5s");
    assertThat(view.input()).isEqualTo("1m 0s");
    assertThat(view.lock()).isEqualTo("20s");
    assertThat(view.merging()).isEqualTo("10s");
    assertThat(view.stages()).containsExactly(
        new WorkflowSummary.Stage(1, "Implementation", "1m 40s", "Unavailable", "1m 5s"),
        new WorkflowSummary.Stage(1, "Merge", "30s", "Unavailable", "20s"));
  }

  @Test
  void keepsHookOutcomesAndReworkSeparateEvenWithHistoricalGaps() {
    final TicketTimeDbo first = event(3, 20, Phase.MANUAL_TEST);
    final TicketTimeDbo second = event(6, 90, Phase.MANUAL_TEST);
    final List<TicketTimeDbo> events = List.of(event(1, 0, Phase.READY), first,
        event(4, 70, Phase.QUEUED), event(5, 80, Phase.WORKING), second);
    final WorkflowHistory workflow = new WorkflowHistory(3, List.of(transition(3, 20, null),
        transition(4, 70, TicketStatus.RUNNING.substate().IMPLEMENTING), transition(6, 90, null),
        transition(9, 150, null)));
    final TicketElapsed elapsed = TicketElapsed.measure(events, start.plusHours(5), List.of())
        .orElseThrow();
    final WorkflowSummary summary = WorkflowSummary.from(elapsed, workflow);
    assertThat(summary.wall()).isEqualTo("20s");
    assertThat(summary.stages().getFirst().iteration()).isEqualTo(2);
    final List<ManualHookDbo> hooks = List.of(new ManualHookDbo(id, first.id(),
        Optional.of(start.plusSeconds(24)), Optional.of(start.plusSeconds(32)), Outcome.FAILED),
        new ManualHookDbo(id, second.id(), Optional.empty(), Optional.empty(), Outcome.SKIPPED));
    assertThat(HookView.from(3, events, workflow, hooks)).containsExactly(
        new HookView(1, "4s", "8s", "Failed"), new HookView(2, "—", "—", "Skipped"),
        new HookView(3, "—", "—", "Unavailable"));
  }

  private TicketTimeDbo event(long version, int offset, Phase phase) {
    return new TicketTimeDbo(id, UUID.randomUUID(), version, start.plusSeconds(offset), phase);
  }

  private TicketTransitionDbo transition(long version, int offset, TicketSubState step) {
    return new TicketTransitionDbo(id, UUID.randomUUID(), version, start.plusSeconds(offset),
        step == null ? TicketStatus.TEST : TicketStatus.RUNNING, Optional.ofNullable(step),
        Optional.empty());
  }
}
