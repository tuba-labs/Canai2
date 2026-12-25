package org.tubalabs.canai.http.investigation.context;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;

record ContextSelection(Set<TicketId> tickets, Set<UUID> products, Set<UUID> lessons,
                        Set<String> categories, Set<UUID> investigations) {
  private static final JsonMapper JSON = JsonMapper.builder()
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

  static ContextSelection empty() {
    return new ContextSelection(new LinkedHashSet<>(),
        new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>());
  }

  static ContextSelection parse(String input) {
    final ContextSelection result = empty();
    try {
      final String[] items = JSON.readValue(input, String[].class);
      if (items == null || items.length == 0) {
        throw unavailable();
      }
      for (final String item : items) {
        if (item == null || !item.contains(":")) {
          throw unavailable();
        }
        final String[] parts = item.split(":", 2);
        switch (parts[0]) {
          case "ticket" -> result.tickets.add(new TicketId(parts[1]));
          case "product" -> result.products.add(UUID.fromString(parts[1]));
          case "lesson" -> result.lessons.add(UUID.fromString(parts[1]));
          case "category" -> result.categories.add(parts[1]);
          case "investigation" -> result.investigations.add(UUID.fromString(parts[1]));
          default -> throw unavailable();
        }
      }
      return result;
    } catch (final JsonProcessingException invalid) {
      throw new IllegalArgumentException("Check the selected context.", invalid);
    }
  }

  static IllegalArgumentException unavailable() {
    return new IllegalArgumentException("A selected item is unavailable. Check the context.");
  }
}
