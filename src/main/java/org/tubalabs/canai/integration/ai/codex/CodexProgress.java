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
import org.tubalabs.canai.integration.ai.activity.AgentActivity;
import org.tubalabs.canai.integration.ai.codex.timing.CodexTiming;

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

  void accept(JsonNode event, ObjectReader json, CodexTiming timing, long time) throws IOException {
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
    final JsonNode update = json.readTree(item.path("text").textValue());
    if (update != null && update.has("activity")) {
      activity(update, timing, time);
    } else {
      message(update);
    }
  }

  private void activity(JsonNode update, CodexTiming timing, long time) {
    final JsonNode value = update.path("progress");
    if (!percent(value) || update.size() != (update.has("status") ? 3 : 2)) {
      return;
    }
    final Optional<String> status = Optional.ofNullable(update.path("status").textValue())
        .filter(text -> !text.isBlank() && text.length() <= 120
            && text.matches("[\\p{L}\\p{N} ,.'’!?()–-]+"));
    AgentActivity.parse(update.path("activity").textValue()).ifPresent(activity -> {
      timing.report(activity, status, time);
      latest = OptionalInt.of(value.intValue());
    });
  }

  private static boolean percent(JsonNode value) {
    return value.isIntegralNumber() && value.canConvertToInt()
        && value.intValue() >= 0 && value.intValue() < 100;
  }

  boolean message(String text, ObjectReader json) throws IOException {
    return message(json.readTree(text));
  }

  private boolean message(JsonNode update) {
    if (update == null || !update.isObject() || !update.has("progress")) {
      return false;
    }
    final JsonNode value = update.path("progress");
    final boolean valid = percent(value);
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
