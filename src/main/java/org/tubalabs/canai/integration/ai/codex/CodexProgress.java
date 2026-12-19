package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectReader;
import java.io.IOException;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.integration.ai.HarnessProgress;

/** Board polling reads the latest numeric report. Editor messages go only to this run's caller. */
@RequiredArgsConstructor
final class CodexProgress {
  private final Consumer<HarnessProgress> updates;
  private volatile OptionalInt latest = OptionalInt.empty();
  private Optional<UUID> thread = Optional.empty();

  Optional<UUID> thread() {
    return thread;
  }

  OptionalInt latest() {
    return latest;
  }

  void accept(JsonNode event, ObjectReader json) throws IOException {
    if ("thread.started".equals(event.path("type").textValue()) && thread.isEmpty()) {
      final String id = event.path("thread_id").asText();
      if (id.matches("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}")) {
        thread = Optional.of(UUID.fromString(id));
      }
      return;
    }
    final JsonNode item = event.path("item");
    if (!"item.completed".equals(event.path("type").textValue())
        || !"agent_message".equals(item.path("type").textValue())
        || !item.path("text").isTextual()) {
      return;
    }
    message(item.path("text").textValue(), json);
  }

  boolean message(String text, ObjectReader json) throws IOException {
    final JsonNode update = json.readTree(text);
    if (update == null || !update.isObject() || !update.has("progress")) {
      return false;
    }
    final JsonNode value = update.path("progress");
    final boolean valid = value.isIntegralNumber() && value.canConvertToInt()
        && value.intValue() >= 0 && value.intValue() < 100;
    if (update.size() == 1 && valid) {
      latest = OptionalInt.of(value.intValue());
      return true;
    }
    final String message = update.path("message").textValue();
    if (update.size() == 2 && (valid || value.isNull()) && message != null
        && !message.isBlank() && message.length() <= 240
        && message.codePoints().noneMatch(Character::isISOControl)) {
      updates.accept(new HarnessProgress(valid ? OptionalInt.of(value.intValue())
          : OptionalInt.empty(), message));
      return true;
    }
    return false;
  }
}
