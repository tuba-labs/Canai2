package org.tubalabs.canai.board.ticket.history;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;

/** Partitions active wall time. A resource wait is already inside its harness attempt. */
public record TicketElapsed(long workerMs, long mergeMs, long resourceMs, long agentMs,
                            long workflowMs, List<Period> periods) {
  public long totalMs() {
    return workerMs + mergeMs + resourceMs + agentMs + workflowMs;
  }

  public static Optional<TicketElapsed> measure(List<TicketTimeDbo> events, OffsetDateTime now,
      List<TicketPromptExchange> history, Function<UUID, Optional<RunTiming>> live) {
    return measure(events, now, AgentAttempt.collect(history, List.of(),
        new WorkflowHistory(0, List.of()),
        id -> live.apply(id).map(timing -> new RunMeasurement(timing, List.of()))));
  }

  public static Optional<TicketElapsed> measure(List<TicketTimeDbo> events, OffsetDateTime now,
      List<AgentAttempt> attempts) {
    final List<Period> periods = new ArrayList<>();
    long worker = 0;
    long merge = 0;
    long workflow = 0;
    long agent = 0;
    long resource = 0;
    long cursor = 0;
    for (int index = 0; index < events.size(); index++) {
      final TicketTimeDbo event = events.get(index);
      final OffsetDateTime end = index + 1 == events.size() ? now : events.get(index + 1).at();
      final long start = Math.max(cursor, event.at().toInstant().toEpochMilli());
      cursor = Math.max(start, end.toInstant().toEpochMilli());
      final Period period = event.phase() == TicketTimeDbo.Phase.WORKING
          ? processing(event, start, cursor, attempts)
          : new Period(event, cursor - start, 0, 0);
      switch (event.phase()) {
        case READY, QUEUED -> worker += period.countedMs();
        case MERGE_QUEUE -> merge += period.countedMs();
        case WORKING -> {
          agent += period.agentMs();
          resource += period.resourceMs();
          workflow += period.countedMs() - period.agentMs() - period.resourceMs();
        }
        default -> {
          if (!periods.isEmpty()) {
            periods.add(period);
          }
          continue;
        }
      }
      periods.add(period);
    }
    if (periods.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(new TicketElapsed(worker, merge, resource, agent, workflow,
        List.copyOf(periods)));
  }

  private static Period processing(TicketTimeDbo event, long start, long end,
      List<AgentAttempt> attempts) {
    long elapsed = 0;
    long resource = 0;
    for (final AgentAttempt attempt : attempts) {
      final long request = attempt.request().timestamp().toInstant().toEpochMilli();
      if (request >= start && request < end && attempt.measurement().isPresent()) {
        final RunTiming run = attempt.measurement().orElseThrow().timing();
        elapsed += run.elapsedMs();
        resource += run.resourceWaitMs().orElse(0);
      }
    }
    // Keep clock adjustments or imported data from taking time out of another period.
    final long measured = Math.min(end - start, elapsed);
    final long waiting = Math.min(measured, resource);
    return new Period(event, end - start, measured - waiting, waiting);
  }

  public record Period(TicketTimeDbo event, long elapsedMs, long agentMs, long resourceMs) {
    public long countedMs() {
      return active() ? elapsedMs : 0;
    }

    public boolean active() {
      return switch (event.phase()) {
        case READY, QUEUED, MERGE_QUEUE, WORKING -> true;
        default -> false;
      };
    }
  }
}
