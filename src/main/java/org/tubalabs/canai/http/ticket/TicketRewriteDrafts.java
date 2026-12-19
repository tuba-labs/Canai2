package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.util.UUID;
import java.util.function.Supplier;
import org.tubalabs.canai.board.prompts.TicketRewriteDraft;
import org.tubalabs.canai.board.ticket.TicketId;

final class TicketRewriteDrafts {
  private TicketRewriteDrafts() {
  }

  static TicketRewriteDraft open(HttpSession session, String board, UUID key,
      Supplier<TicketId> id) {
    return TicketDraftSession.get(session).rewrite(board, key, id);
  }
}
