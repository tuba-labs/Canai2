package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.ContextUsage;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessResult;

/** The RPC acknowledgement has no turn ID. Track the resumed thread's new turn and item. */
@RequiredArgsConstructor
final class CodexCompaction {
  private final UUID thread;
  private final Consumer<String> started;
  private final Consumer<HarnessProgress> progress;
  private final CodexTurnUsage usage;
  private String turn;
  private String item;
  private boolean itemCompleted;
  private boolean completed;
  private boolean accepted;
  private Optional<ContextUsage> previous = Optional.empty();
  private Optional<ContextUsage> context = Optional.empty();

  boolean finished() {
    return accepted && completed;
  }

  HarnessResult result() {
    return new HarnessResult("", Optional.empty(), usage.usage(), Optional.of(thread), context);
  }

  void accept(JsonNode event) {
    if (event.path("id").isIntegralNumber() && event.path("id").longValue() == 3) {
      if (!event.path("result").isObject() || event.has("error")) {
        throw new AgentException("Codex rejected context compaction.");
      }
      accepted = true;
      return;
    }
    final JsonNode params = event.path("params");
    if (!thread.toString().equals(params.path("threadId").textValue()) || completed) {
      return;
    }
    final JsonNode state = params.path("turn");
    final String method = event.path("method").asText();
    if (turn == null) {
      if ("thread/tokenUsage/updated".equals(method)) {
        usage.resume(params.path("tokenUsage"));
        previous = CodexContext.read(params.path("tokenUsage"));
      } else if ("turn/started".equals(method) && state.path("id").isTextual()
          && !state.path("id").textValue().isBlank()) {
        turn = state.path("id").textValue();
        started.accept(turn);
      }
    } else if ("turn/completed".equals(method) && turn.equals(state.path("id").textValue())) {
      if (!itemCompleted || !"completed".equals(state.path("status").textValue())) {
        throw new AgentException("Codex did not complete context compaction.");
      }
      completed = true;
    } else if (turn.equals(params.path("turnId").textValue())) {
      update(method, params);
    }
  }

  private void update(String method, JsonNode params) {
    final JsonNode detail = params.path("item");
    if ("contextCompaction".equals(detail.path("type").textValue())) {
      final String id = detail.path("id").textValue();
      if ("item/started".equals(method) && item == null && id != null && !id.isBlank()) {
        item = id;
        progress.accept(new HarnessProgress(OptionalInt.empty(), "Compacting context…"));
      } else if ("item/completed".equals(method) && item != null && item.equals(id)) {
        itemCompleted = true;
      }
    } else if (item != null && "thread/tokenUsage/updated".equals(method)) {
      final JsonNode counters = params.path("tokenUsage");
      final JsonNode last = counters.path("last");
      if (last.path("inputTokens").asLong() > 0 || last.path("outputTokens").asLong() > 0) {
        usage.update(counters);
      }
      context = CodexContext.recomputed(counters)
          .filter(value -> previous.filter(value::equals).isEmpty());
    }
  }
}
