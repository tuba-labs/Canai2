package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** The event_msg totals share the counter domain of exec and app-server notifications. */
record CodexRollout(CodexSessions sessions, UUID parent, long offset, TokenUsage total) {
  private static final long TAIL_BYTES = 4 * 1024 * 1024;

  static Optional<CodexRollout> snapshot(Path home, ObjectMapper json, UUID id) {
    try {
      final CodexSessions sessions = new CodexSessions(home, json);
      final Path path = sessions.find(id);
      final long offset = Files.size(path);
      // Bound the read while checking the last count against earlier visible measurements.
      final long start = Math.max(0, offset - TAIL_BYTES);
      if (start > 0) {
        try (final BufferedReader header = sessions.open(path, 0)) {
          sessions.header(header, id);
        }
      }
      try (final BufferedReader lines = sessions.open(path, start)) {
        if (start == 0) {
          sessions.header(lines, id);
        } else {
          lines.readLine(); // Skip the partial record at the start of the tail.
        }
        final Optional<TokenUsage> latest = latest(sessions, lines, start > 0);
        return Files.size(path) == offset
            ? latest.map(value -> new CodexRollout(sessions, id, offset, value)) : Optional.empty();
      }
    } catch (final IOException | RuntimeException unavailable) {
      // Optional measurements must never block a launch or expose session contents in logs.
      return Optional.empty();
    }
  }

  private static Optional<TokenUsage> latest(CodexSessions sessions, BufferedReader lines,
      boolean partial) throws IOException {
    // Validate cumulative history against zero so the result stays in the parent's units.
    final CodexTurnUsage history = new CodexTurnUsage(false);
    Optional<TokenUsage> latest = Optional.empty();
    String started = null;
    boolean complete = false;
    for (JsonNode event; (event = sessions.next(lines)) != null; ) {
      final String id = event.path("turn_id").asText("");
      switch (event.path("type").asText()) {
        case "task_started" -> {
          started = id;
          complete = false;
          latest = Optional.empty();
        }
        case "token_count" -> {
          final JsonNode info = event.path("info");
          final Optional<TokenUsage> count = CodexUsage.read(info.path("total_token_usage"));
          if (complete && !latest.equals(count)) {
            return Optional.empty();
          }
          if (count.isPresent()) {
            history.update(count, CodexUsage.read(info.path("last_token_usage")));
          }
          latest = count;
        }
        // A long turn can start before the tail. Never ignore a visible turn mismatch.
        case "task_complete" -> complete = !id.isBlank()
            && (started == null ? partial : id.equals(started));
        default -> { }
      }
    }
    return complete && latest.isPresent() ? history.usage() : Optional.empty();
  }

  Optional<TokenUsage> delta(UUID thread, TokenUsage completion) {
    final boolean fork = !thread.equals(parent);
    try (final BufferedReader lines = sessions.open(sessions.find(thread), fork ? 0 : offset)) {
      if (fork && !inherits(sessions.header(lines, thread))) {
        return Optional.empty();
      }
      final CodexTurnUsage turn = new CodexTurnUsage(total);
      String started = null;
      boolean finished = false;
      for (JsonNode event; (event = sessions.next(lines)) != null; ) {
        final String id = event.path("turn_id").asText("");
        switch (event.path("type").asText()) {
          case "task_started" -> {
            if (started != null || id.isBlank()) {
              return Optional.empty();
            }
            started = id;
          }
          case "token_count" -> {
            if (started != null && !finished) {
              final JsonNode info = event.path("info");
              turn.update(CodexUsage.read(info.path("total_token_usage")),
                  CodexUsage.read(info.path("last_token_usage")));
            }
          }
          case "task_complete" -> {
            if (!id.equals(started) || finished) {
              return Optional.empty();
            }
            finished = true;
          }
          default -> { }
        }
      }
      return finished ? turn.reconcile(completion) : Optional.empty();
    } catch (final IOException | RuntimeException unavailable) {
      return Optional.empty();
    }
  }

  private boolean inherits(JsonNode header) {
    final JsonNode base = header.path("history_base");
    final JsonNode end = base.path("end_byte_offset");
    return parent.toString().equals(header.path("forked_from_id").textValue())
        && parent.toString().equals(base.path("thread_id").textValue())
        && end.isIntegralNumber() && end.canConvertToLong() && end.longValue() == offset;
  }
}
