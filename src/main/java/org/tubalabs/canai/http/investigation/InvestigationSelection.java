package org.tubalabs.canai.http.investigation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketFields;

record InvestigationSelection(UUID id, String revision) {
  static List<InvestigationSelection> parse(List<String> selected) {
    final Map<UUID, InvestigationSelection> checks = new LinkedHashMap<>();
    for (final String value : selected) {
      final String[] parts = value.split(":", 2);
      if (parts.length != 2 || parts[1].isBlank()) {
        throw new IllegalArgumentException("Missing investigation revision.");
      }
      final UUID id = TicketFields.uuid(parts[0]);
      final InvestigationSelection check = new InvestigationSelection(id, parts[1]);
      final InvestigationSelection previous = checks.putIfAbsent(id, check);
      if (previous != null && !previous.equals(check)) {
        throw new IllegalArgumentException("Expected one revision per investigation.");
      }
    }
    return List.copyOf(checks.values());
  }
}
