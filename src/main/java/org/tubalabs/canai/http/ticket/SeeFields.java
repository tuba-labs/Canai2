package org.tubalabs.canai.http.ticket;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;

final class SeeFields {
  private SeeFields() {
  }

  static List<String> selected(TicketGitRepoStorage store, TicketId id) {
    return store.references().list(id).stream().map(TicketId::value).toList();
  }

  static void populate(ModelAndView view, TicketGitRepoStorage store, List<String> selected) {
    final Map<String, String> titles = new HashMap<>();
    for (final String value : selected) {
      try {
        final TicketId id = new TicketId(value);
        titles.put(value, store.historyLoading(id)
            ? "Loading history" : store.metadata(id).title());
      } catch (final IllegalArgumentException | NoSuchElementException | TicketStorageException e) {
        titles.put(value, "Ticket unavailable");
      }
    }
    view.addObject("seeTitles", titles);
    if (!Boolean.TRUE.equals(view.getModel().get("writeProtected"))) {
      view.addObject("seeTargets", store.cachedHeaders())
          .addObject("seePartial", store.displayIncomplete());
    }
  }
}
