package org.tubalabs.canai.app.ticket.execution;

import java.time.OffsetDateTime;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.history.ManualHookDbo;
import org.tubalabs.canai.board.ticket.history.ManualHookDbo.Outcome;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;

/** Observe only the claimed hook process. Never replay it or change its result on a log failure. */
@Slf4j
@RequiredArgsConstructor
final class ManualHookTiming {
  private final TicketExecution execution;
  private final TicketHook hook;
  private final long version;
  private Optional<OffsetDateTime> start = Optional.empty();

  void started() {
    start = Optional.of(execution.store().timeLog().now());
  }

  void record(Outcome outcome) {
    if (hook != TicketHook.BEGIN_MANUAL_TEST) {
      return;
    }
    try {
      final Optional<OffsetDateTime> end = start.isPresent() && outcome != Outcome.STARTED
          ? Optional.of(execution.store().timeLog().now()) : Optional.empty();
      execution.owned(() -> {
        final Optional<TicketTimeDbo> arrival = execution.store().timeLog().history(execution.id())
            .stream().filter(event -> event.ticketVersion() == version
                && event.phase() == Phase.MANUAL_TEST).findFirst();
        if (arrival.isPresent()) {
          save(new ManualHookDbo(execution.id(), arrival.orElseThrow().id(), start, end, outcome));
        }
        return null;
      });
    } catch (final RuntimeException e) {
      log.warn("Could not record manual test hook time for {}", execution.id(), e);
    }
  }

  private void save(ManualHookDbo measurement) {
    final ChildRecords<ManualHookDbo> hooks = execution.store().manualHooks();
    if (hooks.find(execution.id(), measurement.id()).isEmpty()) {
      hooks.create(execution.id(), () -> measurement);
    } else {
      hooks.edit(execution.id(), measurement.id(), previous ->
          previous.outcome() == Outcome.STARTED && previous.started().equals(start)
              ? previous.toBuilder().finished(measurement.finished())
                  .outcome(measurement.outcome()).build() : previous);
    }
  }
}
