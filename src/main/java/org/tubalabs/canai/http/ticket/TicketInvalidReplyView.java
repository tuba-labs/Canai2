package org.tubalabs.canai.http.ticket;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;

record TicketInvalidReplyView(TicketInvalidReplyDbo failure, TicketSubState step, String prompt,
                              String reply, boolean archived, boolean retryQueued) {
  static Optional<TicketInvalidReplyView> find(TicketGitRepoStorage store, TicketDbo ticket,
      List<TicketTransitionDbo> changes) {
    if (ticket.status() == TicketStatus.DONE && !changes.isEmpty()) {
      return changes.getLast().failedRun().flatMap(archive ->
          store.prompts().invalidReply(ticket.id(), archive.exchange())
              .map(failure -> load(store, failure, archive.step(), true)));
    }
    return store.prompts().currentInvalidReply(ticket.id()).map(failure ->
        load(store, failure, ticket.ticketSubState().orElseThrow(), false));
  }

  private static TicketInvalidReplyView load(TicketGitRepoStorage store,
      TicketInvalidReplyDbo failure, TicketSubState step, boolean archived) {
    final String prompt = store.prompts().find(failure.ticketId(), failure.id())
        .map(TicketPromptRequestDbo::message).orElse("");
    final String reply = store.promptResponses().find(failure.ticketId(), failure.id())
        .map(TicketPromptResponseDbo::message).orElse("");
    return new TicketInvalidReplyView(failure, step, prompt, reply, archived,
        !archived && store.currentRetry(failure.ticketId()).isPresent());
  }

  public String stage() {
    return TicketTimeline.stage(TicketStatus.RUNNING, Optional.of(step));
  }

  public boolean merging() {
    return step == TicketStatus.RUNNING.substate().MERGING;
  }
}
