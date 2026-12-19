package org.tubalabs.canai.http.mcp;

import java.util.Map;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.evidence.TicketFilter;

record TicketArguments(Optional<TicketId> id, TicketFilter filter, int limit,
                       Optional<String> cursor) {
  static TicketArguments parse(TicketTool tool, Map<String, Object> supplied) {
    final Map<String, Object> args = supplied == null ? Map.of() : supplied;
    if (!tool.properties().keySet().containsAll(args.keySet())
        || (tool != TicketTool.SEARCH_TICKETS && !args.containsKey("id"))) {
      throw new IllegalArgumentException();
    }
    final Object size = args.getOrDefault("limit", 20);
    if (!(size instanceof Integer limit) || limit < 1 || limit > 100) {
      throw new IllegalArgumentException();
    }
    final TicketFilter filter = new TicketFilter(string(args, "text", 512),
        string(args, "category", 256), string(args, "status", 7).map(TicketStatus::valueOf));
    return new TicketArguments(string(args, "id", 16).map(TicketId::new), filter, limit,
        string(args, "cursor", 128));
  }

  private static Optional<String> string(Map<String, Object> args, String field, int max) {
    if (!args.containsKey(field)) {
      return Optional.empty();
    }
    if (!(args.get(field) instanceof String value) || value.isBlank() || value.length() > max) {
      throw new IllegalArgumentException();
    }
    return Optional.of(value);
  }
}
