package org.tubalabs.canai.http;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.files.TicketNotice;

/** Only the latest event (including ties) and input requests computed outside ticket history. */
record BoardAction(String at, Map<String, String> events, Map<String, String> dependencies) {
  private static final DateTimeFormatter UTC = new DateTimeFormatterBuilder()
      .appendInstant(9).toFormatter();

  @JsonProperty("key")
  String key() {
    final String identity = at + "/" + String.join(",", events.keySet()) + "/"
        + String.join(",", dependencies.keySet());
    return UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8)).toString();
  }

  static final class Latest {
    private final String at;
    private final Map<String, String> events = new TreeMap<>();
    private final Map<String, String> dependencies = new TreeMap<>();

    Latest(TicketGitRepoStorage store) {
      at = store.displayNotices().values().stream().findFirst()
          .map(TicketNotice::at).map(UTC::format).orElse("");
      store.displayNotices().forEach((id, notice) -> {
        final String label = switch (notice.kind()) {
          case REGISTERED -> "Ticket registered";
          case NEEDS_INPUT -> "Needs input";
          case FAILED -> "Ticket failed";
        };
        events.put(id + "/" + notice.sequence(), describe(label, store.metadata(id)));
      });
    }

    void includeDependency(BoardCard card, boolean attention) {
      if (attention && card.attention().isEmpty()) {
        dependencies.put(card.ticket().id().value(), describe("Needs input", card.ticket()));
      }
    }

    private static String describe(String action, TicketMetadata ticket) {
      return action + " — " + ticket.id().shortId() + " " + ticket.title();
    }

    BoardAction snapshot() {
      return new BoardAction(at, events, dependencies);
    }
  }
}
