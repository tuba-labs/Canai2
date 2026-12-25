package org.tubalabs.canai.http.ticket;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;

record TicketInvalidReplyView(TicketInvalidReplyDbo failure, TicketSubState step,
                              boolean archived, boolean correctable) {
  static Optional<TicketInvalidReplyView> find(TicketGitRepoStorage store, TicketDbo ticket,
      List<TicketTransitionDbo> changes) {
    if (ticket.status() == TicketStatus.DONE && !changes.isEmpty()) {
      return changes.getLast().failedRun().flatMap(archive ->
          store.prompts().invalidReply(ticket.id(), archive.exchange())
              .map(failure -> new TicketInvalidReplyView(failure, archive.step(), true, false)));
    }
    return store.prompts().currentInvalidReply(ticket.id()).map(failure ->
        new TicketInvalidReplyView(failure, ticket.ticketSubState().orElseThrow(), false,
            store.prompts().find(ticket.id(), failure.id()).orElseThrow().correctable()));
  }

  public String stage() {
    return TicketTimeline.stage(TicketStatus.RUNNING, Optional.of(step));
  }

  public boolean merging() {
    return step == TicketStatus.RUNNING.substate().MERGING;
  }
}
