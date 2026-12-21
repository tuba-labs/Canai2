package org.tubalabs.canai.board.ticket.evidence;

import java.util.Locale;
import java.util.Optional;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;

public record TicketFilter(Optional<String> text, Optional<String> category,
                           Optional<TicketStatus> status) {
  public TicketFilter {
    text = text.map(query -> query.toLowerCase(Locale.ROOT));
    category = category.map(MemoryCategoryName::key).map(MemoryCategoryName::require);
  }

  boolean matchesText(String value) {
    return text.isEmpty() || value.toLowerCase(Locale.ROOT).contains(text.orElseThrow());
  }

  static boolean matchesCategory(String value, String selected) {
    return MemoryCategoryName.key(value).equals(MemoryCategoryName.key(selected));
  }
}
