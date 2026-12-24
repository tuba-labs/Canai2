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
      // Long investigations can have very large transcripts. Only the last count is relevant.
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
        Optional<TokenUsage> latest = Optional.empty();
        boolean complete = false;
        for (JsonNode event; (event = sessions.next(lines)) != null; ) {
          switch (event.path("type").asText()) {
            case "task_started" -> {
              complete = false;
              latest = Optional.empty();
            }
            case "token_count" -> latest = CodexUsage.read(event.path("info")
                .path("total_token_usage"));
            case "task_complete" -> complete = true;
            default -> { }
          }
        }
        return complete && Files.size(path) == offset
            ? latest.map(value -> new CodexRollout(sessions, id, offset, value)) : Optional.empty();
      }
    } catch (final IOException | RuntimeException unavailable) {
      // Optional measurements must never block a launch or expose session contents in logs.
      return Optional.empty();
    }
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
