package org.tubalabs.canai.board.ticket.boardstate;

import org.tubalabs.canai.board.ticket.TicketDbo;

/**
 * use a fixed filename for ticket designdocuments for example
 * $rootStorageFolder/designs/ticketId.md
 */
public interface TicketRunningDesignService {

  void saveDesign(TicketDbo ticket, String designDocumentText);

  String getDesignDocument(TicketDbo ticket);
}
