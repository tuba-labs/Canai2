package org.tubalabs.canai.app.ticket.execution;

import java.util.Optional;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.MergeRefs;

/** The browser evidence covers only this source on the original ticket base. */
record MicroMerge(TicketMergeDbo merge, String base) {
  static boolean matches(TicketMergeDbo merge, TicketPromptRequestDbo request) {
    return request.type() == PromptType.MICRO_IMPLEMENTATION
        && merge.implementation().filter(revision -> revision.exchange().equals(request.id())
            && revision.source().equals(merge.source())).isPresent();
  }

  boolean unchanged(TicketMergePlan plan, MergeRefs refs) {
    if (!plan.checkpoint().implementation().equals(merge.implementation())
        || !refs.source().equals(merge.source()) || refs.tag().isPresent()) {
      throw GitFailure.CHECKPOINT_CHANGED.failure();
    }
    return refs.target().equals(base);
  }

  AttemptDiagnostics diagnostics(Optional<MergeRefs> inputs) {
    return new AttemptDiagnostics(merge.ticketId(), merge.implementation().orElseThrow().exchange(),
        TicketStatus.RUNNING.substate().MICRO_IMPLEMENTATION, Optional.of(merge.source()),
        inputs.map(MergeRefs::target));
  }

  static void queueAssessment(TicketExecution execution) {
    queue(execution, TicketStatus.RUNNING.substate().MERGING);
  }

  static void escalate(TicketExecution execution) {
    queue(execution, TicketStatus.RUNNING.substate().IMPLEMENTING);
  }

  private static void queue(TicketExecution execution, TicketSubState step) {
    execution.owned(() -> execution.store().tickets().saveTicket(execution.ticket().toBuilder()
        .ticketSubState(Optional.of(step)).ready(true).build()));
  }
}
