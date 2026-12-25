package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.activity.AgentActivity;
import org.tubalabs.canai.integration.ai.activity.WhipReaction;
import org.tubalabs.canai.integration.ai.codex.timing.CodexTiming;

/** Board polls read live ticket reports. Editor messages go only to this run's caller. */
@RequiredArgsConstructor
final class CodexProgress {
  private final Consumer<HarnessProgress> updates;
  private final CodexTiming live;
  private final UUID run = UUID.randomUUID();
  private long reactionSequence;
  private volatile OptionalInt latest = OptionalInt.empty();
  private Optional<UUID> thread = Optional.empty();

  CodexProgress(Consumer<HarnessProgress> updates) {
    this(updates, new CodexTiming());
  }

  void command(JsonNode item, String event) {
    live.command(item, event, live.elapsedMs());
  }

  boolean report(JsonNode item) {
    if (item != null && item.has("progress") && (item.has("activity") || item.has("whip"))) {
      activity(item, live, live.elapsedMs());
      return true;
    }
    return message(item);
  }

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
    if (update != null && (update.has("activity") || update.has("whip"))) {
      activity(update, timing, time);
    } else if (message(update) && update.size() == 1) {
      timing.clearReaction();
    }
  }

  private void activity(JsonNode update, CodexTiming timing, long time) {
    final JsonNode value = update.path("progress");
    final boolean paired = !update.has("activity") && update.has("message") && update.has("whip");
    final int fields = 2 + (update.has("status") ? 1 : 0) + (update.has("whip") ? 1 : 0);
    if (!percent(value) || update.size() != (paired ? 3 : fields)) {
      return;
    }
    final Optional<String> status = description(update.path(paired ? "message" : "status"), 120);
    final Optional<AgentActivity> reported = paired ? Optional.of(AgentActivity.OTHER)
        : AgentActivity.parse(update.path("activity").textValue());
    reported.ifPresent(activity -> {
      timing.report(activity, status, reaction(update.path("whip")), time);
      latest = OptionalInt.of(value.intValue());
    });
  }

  private Optional<WhipReaction> reaction(JsonNode field) {
    // In-flight prompts from before the upgrade request a single string.
    if (field.isTextual()) {
      return description(field, 140)
          .map(line -> new WhipReaction(run, ++reactionSequence, List.of(line)));
    }
    if (!field.isArray() || field.isEmpty() || field.size() > 3) {
      return Optional.empty();
    }
    final List<String> lines = new ArrayList<>();
    for (final JsonNode item : field) {
      final Optional<String> line = description(item, 140);
      if (line.isEmpty()) {
        return Optional.empty();
      }
      lines.add(line.get());
    }
    return Optional.of(new WhipReaction(run, ++reactionSequence, lines));
  }

  private static Optional<String> description(JsonNode field, int limit) {
    return Optional.ofNullable(field.textValue())
        .filter(text -> !text.isBlank() && text.length() <= limit
            && text.matches("[\\p{L}\\p{N} ,.'’!?():;…–—-]+"));
  }

  private static boolean percent(JsonNode value) {
    return value.isIntegralNumber() && value.canConvertToInt()
        && value.intValue() >= 0 && value.intValue() < 100;
  }

  boolean message(String text, ObjectReader json) throws IOException {
    return message(json.readTree(text));
  }

  boolean message(JsonNode update) {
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
