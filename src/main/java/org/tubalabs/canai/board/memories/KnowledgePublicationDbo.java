package org.tubalabs.canai.board.memories;

import java.util.NoSuchElementException;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** An interrupted publication is eligible only if the same tested checkpoint was committed. */
record KnowledgePublicationDbo(KnowledgeOrigin origin, int iteration, String verified, long order) {
  boolean eligible(TicketGitRepoStorage tickets) {
    try {
      return tickets.reviewEvidence(origin.ticketId(), iteration)
          .filter(merge -> merge.source().equals(origin.source())
              && merge.knowledgeExchange().filter(origin.exchange()::equals).isPresent()
              && merge.verified().orElse(merge.source()).equals(verified)).isPresent();
    } catch (final TicketDataException | NoSuchElementException e) {
      // Deleted tickets and interrupted writes reported in Problems cannot authorize publication.
      return false;
    }
  }
}
