package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.web.util.WebUtils;
import org.tubalabs.canai.board.prompts.TicketRewriteDraft;
import org.tubalabs.canai.board.ticket.TicketId;

final class TicketRewriteDrafts {
  private TicketRewriteDrafts() {
  }

  static TicketRewriteDraft open(HttpSession session, String board, UUID key,
      Supplier<TicketId> id) {
    synchronized (WebUtils.getSessionMutex(session)) {
      final String name = TicketRewriteDrafts.class.getName() + "." + board + "." + key;
      if (session.getAttribute(name) instanceof TicketRewriteDraft existing) {
        return existing;
      }
      final TicketRewriteDraft draft = new TicketRewriteDraft(id.get());
      session.setAttribute(name, draft);
      return draft;
    }
  }
}
