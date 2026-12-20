package org.tubalabs.canai.board.ticket.persistence;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketBlocker.Kind;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo.Operation;

/** Only conditions with an independent verification path. Never infer authority from prose. */
record RepairEligibility(TicketGitRepoStorage store) {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();
  private static final Set<String> CHECKOUT = Set.of("CHECKOUT_FAILED", "CHECKOUT_CREATE_FAILED",
      "BASE_MISSING", "LOCAL_GIT_FAILED", "GIT_TIMEOUT");
  private static final Set<String> HARNESS = Set.of("HARNESS_UNAVAILABLE", "HARNESS_START_FAILED",
      "HARNESS_EXECUTION_FAILED", "HARNESS_TIMEOUT", "HARNESS_EXIT_FAILED");

  Optional<Operation> operation(TicketMetadata ticket, UUID exchange) {
    final TicketSubState step = ticket.ticketSubState().orElse(null);
    if (ticket.status() != TicketStatus.RUNNING || ticket.type() != TicketType.IMPLEMENTATION
        || ticket.ready() || ticket.releaseCandidate().isPresent()
        || store.workBlocker(ticket.id()).filter(item -> item.kind() == Kind.EXECUTION_ERROR
            && item.reference().equals(exchange)).isEmpty()
        || store.retry(ticket.id(), exchange).isPresent()) {
      return Optional.empty();
    }
    return store.prompts().diagnostic(ticket.id(), exchange)
        .filter(data -> data.stage() == step).flatMap(data -> supported(ticket, data));
  }

  private Optional<Operation> supported(TicketMetadata ticket, TicketDiagnosticDbo data) {
    if (data.stage() == STEPS.MERGING) {
      final boolean build = data.origin() == Origin.AGENT && data.code().equals("BUILD_CONFLICT")
          && ticket.responseVersion() == 0 && store.prompts().workFailure(ticket.id(), data.id())
              .filter(item -> item.kind() == TicketWorkFailureDbo.Kind.BUILD_CONFLICT).isPresent();
      final boolean checkout = data.origin() == Origin.CHECKOUT
          && data.code().equals("MERGE_CHECKOUT_FAILED");
      if (!build && !checkout) {
        return Optional.empty();
      }
      return merge(ticket).filter(item -> item.verified().isEmpty()
          && item.inputs().filter(refs -> refs.tag().isEmpty()
              && data.sourceRevision().filter(refs.source()::equals).isPresent()
              && data.targetRevision().filter(refs.target()::equals).isPresent()).isPresent())
          .map(item -> build ? Operation.BUILD : Operation.MERGE);
    }
    if (data.stage() != STEPS.DESIGNING && data.stage() != STEPS.IMPLEMENTING
        || merge(ticket).flatMap(TicketMergeDbo::reworkExchange).isPresent()) {
      return Optional.empty();
    }
    if (data.origin() == Origin.CHECKOUT && CHECKOUT.contains(data.code())
        && data.targetRevision().isPresent()) {
      return Optional.of(Operation.CHECKOUT);
    }
    if (data.origin() == Origin.HARNESS && HARNESS.contains(data.code())
        && data.sourceRevision().isPresent()) {
      return Optional.of(Operation.EXECUTION);
    }
    return Optional.empty();
  }

  private Optional<TicketMergeDbo> merge(TicketMetadata ticket) {
    return store.merges().find(ticket.id(), TicketMergeDbo.key(ticket.id()));
  }
}
