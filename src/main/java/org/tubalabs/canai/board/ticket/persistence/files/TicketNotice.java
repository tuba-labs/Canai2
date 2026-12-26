package org.tubalabs.canai.board.ticket.persistence.files;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;

/** The latest important transaction, independent of the ticket's current lane and last edit. */
public record TicketNotice(long sequence, Instant at, Kind kind) {
  public enum Kind {
    REGISTERED, NEEDS_INPUT, FAILED
  }

  static Optional<TicketNotice> from(TicketEvent event, Map<String, String> before) {
    final Map<String, String> writes = event.writes();
    if (event.sequence() == 1 || writes.size() == 1) {
      return Optional.empty();
    }
    try {
      for (final String key : writes.keySet()) {
        if (!key.startsWith("timing/")) {
          continue;
        }
        final TicketTimeDbo time = TicketYaml.decode(writes.get(key), TicketTimeDbo.class);
        if (time.phase() == Phase.NEEDS_INPUT) {
          final boolean interview = writes.keySet().stream().anyMatch(k -> k.startsWith("input/"));
          return Optional.of(new TicketNotice(event.sequence(), time.at().toInstant(),
              interview ? Kind.NEEDS_INPUT : Kind.FAILED));
        }
        if (time.phase() == Phase.PAUSED && failure(writes)
            || time.phase() == Phase.WORKING && releaseFailure(writes, before)) {
          return Optional.of(new TicketNotice(event.sequence(), time.at().toInstant(),
              Kind.FAILED));
        }
      }
    } catch (final IOException | IllegalArgumentException invalid) {
      // A display hint must never interrupt an append. Typed record reads report invalid data.
    }
    return Optional.empty();
  }

  private static boolean failure(Map<String, String> writes) throws IOException {
    // A user pause, a readiness toggle and a failed attempt can all stop the active clock.
    for (final String key : writes.keySet()) {
      if (key.startsWith("publications/") || key.startsWith("cancellations/")
          || key.endsWith("/work_failure.yml") || key.endsWith("/invalid_reply.yml")) {
        return true;
      }
      if (key.endsWith("/response.yml")
          && !TicketYaml.decode(writes.get(key), ObjectNode.class).path("paused").asBoolean()) {
        return true;
      }
    }
    return false;
  }

  private static boolean releaseFailure(Map<String, String> writes, Map<String, String> before)
      throws IOException {
    if (!writes.containsKey("ticket.yml")
        || writes.keySet().stream().noneMatch(key -> key.startsWith("transitions/"))) {
      return false;
    }
    final String step = TicketYaml.decode(writes.get("ticket.yml"), ObjectNode.class)
        .path("substate").asText();
    return step.equals("PREPARATION_FAILED") || step.equals("AWAITING_ACCEPTANCE")
        && before.containsKey("ticket.yml") && TicketYaml.decode(before.get("ticket.yml"),
            ObjectNode.class).path("substate").asText().equals("RELEASING");
  }
}
