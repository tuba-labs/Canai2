package org.tubalabs.canai.board.ticket.memory;

import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketDbo;

public interface MemoryCategoryService {
  record Response(
      /** The new mutated dbo with the comment added */
      TicketDbo dbo,
      /** The added category */
      String changed) {
  }

  Response addCategory(@NonNull TicketDbo ticketDbo, @NonNull String category);

  Response removeCategory(@NonNull TicketDbo ticketDbo, @NonNull String category);
}
