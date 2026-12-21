package org.tubalabs.canai.board.ticket.diagnostic;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;

/** Read alongside the current blocker under the ticket lock. No Git or AI calls. */
public record TicketDiagnostics(TicketGitRepoStorage store) {
  public Optional<TicketExplanation> explain(TicketMetadata ticket, TicketBlocker blocker) {
    if (blocker.kind() == TicketBlocker.Kind.INTERVIEW
        || blocker.kind() == TicketBlocker.Kind.AI_TESTS) {
      return Optional.empty();
    }
    final DiagnosticStep step = DiagnosticStep.from(ticket);
    final Optional<TicketDiagnosticDbo> evidence = read(ticket.id(), blocker.reference(),
        ticket.ticketSubState().orElseThrow());
    final RecoveryActions actions = RecoveryActions.forBlocker(store, ticket, blocker);
    final Diagnosis diagnosis;
    if (blocker.kind() == TicketBlocker.Kind.INVALID_REPLY) {
      diagnosis = invalid(step, evidence);
    } else {
      final Optional<Kind> kind = store.prompts().workFailure(ticket.id(), blocker.reference())
          .map(TicketWorkFailureDbo::kind);
      diagnosis = switch (kind.orElse(Kind.AGENT)) {
        case BUILD_CONFLICT -> Diagnosis.buildConflict(step);
        case MERGE_RETRIES_EXHAUSTED -> new Diagnosis(
            "Testing changed again after three automatic merge retries.",
            "No push was attempted. The implementation is preserved on the ticket branch.", "");
        default -> evidence.map(data -> Diagnosis.execution(step, data))
            .orElseGet(() -> Diagnosis.unknown(step));
      };
    }
    return Optional.of(explain(step, actions, diagnosis, evidence));
  }

  public Optional<TicketExplanation> cleanup(TicketCancellationDbo job) {
    if (!job.failed()) {
      return Optional.empty();
    }
    final DiagnosticStep step = DiagnosticStep.CLEANUP;
    final Optional<TicketDiagnosticDbo> evidence = read(job.ticketId(),
        job.exchange().orElseThrow(), TicketStatus.RUNNING.substate().CANCELING);
    final Diagnosis diagnosis = job.state() == State.INVALID_REPLY ? invalid(step, evidence)
        : evidence.map(data -> Diagnosis.execution(step, data))
            .orElseGet(() -> Diagnosis.unknown(step));
    final boolean linked = store.recoveries().linked(job.ticketId(), job.exchange().orElseThrow());
    return Optional.of(explain(step, RecoveryActions.cleanup(linked), diagnosis, evidence));
  }

  public static String workflow(TicketMetadata ticket) {
    return DiagnosticStep.from(ticket).workflow();
  }

  public Optional<TicketDiagnosticDbo> read(TicketId id, UUID exchange, TicketSubState stage) {
    try {
      return store.prompts().diagnostic(id, exchange).filter(data -> data.stage() == stage);
    } catch (final TicketDataException e) {
      // Storage reports malformed optional evidence in Problems. Keep recovery available.
      return Optional.empty();
    }
  }

  private static Diagnosis invalid(DiagnosticStep step, Optional<TicketDiagnosticDbo> evidence) {
    return Diagnosis.invalid(step, evidence.map(ReplyRequirements::explain)
        .orElse("The saved reply did not meet this step's response requirements."));
  }

  private static TicketExplanation explain(DiagnosticStep step, RecoveryActions actions,
      Diagnosis diagnosis, Optional<TicketDiagnosticDbo> evidence) {
    return new TicketExplanation(step.workflow(), diagnosis.problem(), diagnosis.state(),
        actions.next(step, diagnosis.advice()), actions,
        actions.otherOptions(step, diagnosis.advice()),
        evidence.map(DiagnosticEvidence::describe).orElse(List.of()));
  }
}
