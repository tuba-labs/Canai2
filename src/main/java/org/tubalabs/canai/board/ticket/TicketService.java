package org.tubalabs.canai.board.ticket;

import java.util.List;
import java.util.Optional;

public interface TicketService {
  /** Issues an unreserved candidate for an unsaved draft. */
  TicketId newDraftId();

  TicketDbo createTicket(TicketDraft draft);

  TicketDbo editReleaseCandidate(TicketId id, long version, ReleaseCandidate release);

  Optional<TicketDbo> find(TicketId id);

  List<TicketMetadata> listActive();

  /**
   * Checks the supplied core version and owns the completion date and testing iteration.
   */
  TicketDbo saveTicket(TicketDbo ticket);
}
