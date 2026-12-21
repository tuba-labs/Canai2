package org.tubalabs.canai.app.ticket.execution;

import java.util.Optional;
import java.util.UUID;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.agent.AgentObservation;
import org.tubalabs.canai.board.ticket.history.TicketPreparationDbo;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.preparation.Preparation;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer;

@Slf4j
@RequiredArgsConstructor
@Accessors(fluent = true)
final class TicketPreparation {
  @Getter
  private final PreparationTimer timer;
  private boolean recorded;

  TicketExecution next(TicketExecution execution) {
    return recorded ? execution.withPreparation(new TicketPreparation(new PreparationTimer()))
        : execution;
  }

  void reusedReply() {
    recorded = true;
  }

  void partial(TicketExecution execution, String step) {
    if (!recorded && execution.lease().agent().isEmpty()) {
      final Preparation timing = timer.snapshot(step, Optional.empty());
      if (timing.milliseconds().keySet().stream().anyMatch(phase -> phase != Phase.SCHEDULING)) {
        save(execution, execution.lease().token(), timing, Optional.empty());
      }
    }
  }

  void record(TicketExecution execution, TicketPromptRequestDbo request, Optional<HarnessRun> run) {
    recorded = true;
    final Preparation timing = timer.snapshot(request.type().name(),
        run.flatMap(HarnessRun::firstModelRequest));
    save(execution, request.id(), timing, run);
  }

  private static void save(TicketExecution execution, UUID id, Preparation timing,
      Optional<HarnessRun> run) {
    // Preserve the interrupt for workflow cancellation after writing completed measurements.
    final boolean interrupted = Thread.interrupted();
    try {
      execution.owned(() -> {
        final ChildRecords<TicketPreparationDbo> records = execution.store().preparations();
        final Optional<TicketPreparationDbo> saved = records.find(execution.id(), id);
        final boolean attaching = execution.lease().agent()
            .filter(agent -> agent.exchange().equals(id)).isPresent();
        if (attaching && saved.isEmpty()) {
          return null;
        }
        final Preparation base = attaching ? saved.orElseThrow().timing() : timing;
        final Preparation updated = run.filter(AgentObservation.class::isInstance)
            .map(AgentObservation.class::cast).flatMap(AgentObservation::startup)
            .map(startup -> startup.apply(base)).orElse(base);
        if (saved.isEmpty()) {
          records.create(execution.id(), () -> new TicketPreparationDbo(execution.id(), id,
              updated));
        } else if (!saved.get().timing().equals(updated)) {
          records.edit(execution.id(), id, old -> old.toBuilder().timing(updated).build());
        }
        return null;
      });
    } catch (final RuntimeException failure) {
      log.warn("Could not record preparation for {}", id, failure);
    } finally {
      if (interrupted) {
        Thread.currentThread().interrupt();
      }
    }
  }
}
