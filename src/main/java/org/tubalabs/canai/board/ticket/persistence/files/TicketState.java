package org.tubalabs.canai.board.ticket.persistence.files;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.Getter;
import lombok.experimental.Accessors;

/** Mutated under the ticket write lock or during private replay. */
@Getter
@Accessors(fluent = true)
final class TicketState {
  private long sequence;
  private TicketChange lastChange = TicketChange.UPDATED;
  private Optional<TicketNotice> notice = Optional.empty();
  private final Map<String, Object> revisions = new HashMap<>();
  private final Map<String, String> text = new HashMap<>();
  private final Map<String, String> binaries = new HashMap<>();

  Stream<String> keys() {
    return Stream.concat(text.keySet().stream(), binaries.keySet().stream());
  }

  void apply(TicketEvent event) {
    lastChange = TicketChange.from(event, text);
    notice = TicketNotice.from(event, text).or(() -> notice);
    for (final String removed : event.removals()) {
      final String prefix = removed + "/";
      revisions.keySet().removeIf(key -> key.startsWith(prefix));
      text.keySet().removeIf(key -> key.equals(removed) || key.startsWith(prefix));
      binaries.keySet().removeIf(key -> key.equals(removed) || key.startsWith(prefix));
    }
    // Invalidate a complete logical record when any of its text parts changes.
    final Object revision = new Object();
    Stream.concat(event.removals().stream(), event.writes().keySet().stream())
        .forEach(key -> revisions.put(parent(key), revision));
    text.putAll(event.writes());
    binaries.putAll(event.binaries());
    sequence = event.sequence();
  }

  Object revision(String key) {
    return revisions.get(parent(key));
  }

  private static String parent(String key) {
    return key.substring(0, key.lastIndexOf('/') + 1);
  }
}
