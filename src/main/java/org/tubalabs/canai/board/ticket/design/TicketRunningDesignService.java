package org.tubalabs.canai.board.ticket.design;

import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;

/** The current Markdown design for one ticket. */
public interface TicketRunningDesignService {

  void saveDesign(TicketId ticket, String designDocumentText);

  Optional<String> getDesignDocument(TicketId ticket);
}
