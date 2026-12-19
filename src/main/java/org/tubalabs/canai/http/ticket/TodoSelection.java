package org.tubalabs.canai.http.ticket;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.board.ticket.TicketId;

record TodoSelection(TicketId id, long version) {
  static List<TodoSelection> parse(List<String> selected) {
    final Map<TicketId, TodoSelection> checks = new LinkedHashMap<>();
    try {
      for (final String value : selected) {
        final String[] parts = value.split(":", 2);
        final TicketId id = new TicketId(parts[0]);
        final long version = parts.length == 2 ? Long.parseLong(parts[1]) : 0;
        final TodoSelection check = new TodoSelection(id, version);
        final TodoSelection previous = checks.putIfAbsent(id, check);
        if (version < 1 || previous != null && !previous.equals(check)) {
          throw new IllegalArgumentException("Expected one positive version per ticket.");
        }
      }
    } catch (final IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid To do selection", e);
    }
    return List.copyOf(checks.values());
  }
}
