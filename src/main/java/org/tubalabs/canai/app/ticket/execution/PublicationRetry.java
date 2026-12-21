package org.tubalabs.canai.app.ticket.execution;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.diagnostic.TicketDiagnostics;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.board.ticket.prompts.TicketRetryDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.MergeRefs;

/** Only the retry of the current, successfully answered merge may use its verified result. */
record PublicationRetry(TicketRetryDbo request, TicketDiagnosticDbo original) {
  static Optional<PublicationRetry> current(TicketExecution execution, TicketDbo ticket) {
    if (!ticket.ready() || ticket.releaseCandidate().isPresent()
        || ticket.status() != TicketStatus.RUNNING
        || ticket.ticketSubState().orElseThrow() != TicketStatus.RUNNING.substate().MERGING) {
      return Optional.empty();
    }
    final TicketGitRepoStorage store = execution.store();
    return store.currentRetry(ticket.id()).filter(retry -> retry.automaticMergeRetry().isEmpty())
        .flatMap(retry -> {
          final UUID exchange = store.publications().exchange(ticket.id(), retry.id());
          return TicketStepHistory.latest(execution, ticket)
              .filter(item -> item.request().id().equals(exchange)
                  && item.request().type() == retry.operation()
                  && item.response().filter(reply -> reply.successfullyCalled()).isPresent())
              .flatMap(item -> store.prompts().workFailure(ticket.id(), exchange))
              .filter(failure -> failure.kind() == Kind.VERIFICATION)
              .flatMap(failure -> new TicketDiagnostics(store).read(ticket.id(), exchange,
                  ticket.ticketSubState().orElseThrow()))
              .filter(data -> data.origin() == Origin.GIT && data.resultRevision().isPresent()
                  && data.sourceRevision().isPresent() && data.targetRevision().isPresent())
              .map(data -> new PublicationRetry(retry, data));
        });
  }

  AttemptDiagnostics attempt() {
    return new AttemptDiagnostics(request.ticketId(), request.id(), original.stage(),
        original.sourceRevision(), original.targetRevision());
  }

  String head() {
    return original.resultRevision().orElseThrow();
  }

  boolean matches(MergeRefs refs) {
    return original.targetRevision().filter(refs.target()::equals).isPresent();
  }

  void check(TicketMergeDbo merge) {
    final MergeRefs refs = merge.inputs().orElseThrow(GitFailure.CHECKPOINT_CHANGED::failure);
    if (!merge.verified().equals(original.resultRevision())
        || !refs.source().equals(original.sourceRevision().orElseThrow())
        || !refs.target().equals(original.targetRevision().orElseThrow())
        || merge.implementation().filter(item -> !item.source().equals(refs.source()))
            .isPresent()) {
      throw GitFailure.CHECKPOINT_CHANGED.failure();
    }
  }
}
