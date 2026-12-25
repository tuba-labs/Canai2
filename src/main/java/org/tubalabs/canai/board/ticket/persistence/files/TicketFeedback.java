package org.tubalabs.canai.board.ticket.persistence.files;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.tubalabs.canai.board.ticket.TicketId;

/** Allow only current human feedback records to leave a pinned archive stream. */
public record TicketFeedback(boolean review, Map<String, String> records, Set<String> categories) {
  public static TicketFeedback read(InputStream input, TicketId id) throws IOException {
    final TicketState state = TicketEvent.replay(input, id.value());
    final String header = state.text().get("ticket.yml");
    if (header == null) {
      throw new IOException("Missing ticket header");
    }
    final String type = TicketYaml.type(header);
    final Map<String, String> records = new TreeMap<>();
    state.text().forEach((key, text) -> {
      if (eligible(key) && text.getBytes(UTF_8).length <= 1_048_576) {
        records.put(key, text);
      }
    });
    final Set<String> categories = new HashSet<>();
    for (final Map.Entry<String, String> entry : state.text().entrySet()) {
      if (entry.getKey().matches("categories/[^/]+/metadata[.]yml")) {
        categories.add(TicketYaml.category(entry.getValue()));
      }
    }
    return new TicketFeedback(type.equals("DREAMING") || type.equals("CODE_HEALTH"), records,
        Set.copyOf(categories));
  }

  public static String category(String metadata) {
    try {
      return TicketYaml.category(metadata);
    } catch (final IOException failure) {
      throw new UncheckedIOException("Cannot read archived category.", failure);
    }
  }

  public static boolean eligible(String path) {
    return path.matches("ticket[.]yml|(description|design)[.]md|(comments|testableGoals|input)/.+/"
        + "((metadata|goal)[.]yml|(body|description|testedGoalText|comment|question|answer)[.]md)");
  }
}
