package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectReader;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.ContextUsage;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;

/** Only agent items in the submitted turn can publish text or supply its final reply. */
final class CodexServerTurn {
  private final UUID thread;
  private final String turn;
  private final HarnessRequest.ResponseText listener;
  private final CodexProgress progress;
  private final ObjectReader reader;
  private final CodexTurnUsage usage;
  private final CodexTools tools;
  private final Optional<CodexMedia> media;
  private String active;
  private String commentary;
  private String response;
  private Optional<ContextUsage> context = Optional.empty();

  CodexServerTurn(UUID thread, String turn, HarnessRequest request, ObjectReader reader,
      CodexTurnUsage usage, Optional<CodexMedia> media) {
    this(thread, turn, request, reader, usage, media, new CodexProgress(request.progress()));
  }

  CodexServerTurn(UUID thread, String turn, HarnessRequest request, ObjectReader reader,
      CodexTurnUsage usage, Optional<CodexMedia> media, CodexProgress progress) {
    this.media = media;
    this.thread = thread;
    this.turn = turn;
    this.reader = reader;
    this.usage = usage;
    tools = new CodexTools(request.counters());
    listener = request.responseText().orElseThrow();
    this.progress = progress;
  }

  boolean terminal(JsonNode event) {
    final JsonNode params = event.path("params");
    return "turn/completed".equals(event.path("method").textValue())
        && thread.toString().equals(params.path("threadId").textValue())
        && turn.equals(params.path("turn").path("id").textValue());
  }

  HarnessResult finish(String status) {
    if (!"completed".equals(status) || response == null || active != null) {
      throw new AgentException("Codex turn did not supply a completed answer.");
    }
    return new HarnessResult(response, Optional.empty(), usage.usage(), Optional.of(thread),
        context);
  }

  void accept(JsonNode event) {
    final JsonNode params = event.path("params");
    if (thread.toString().equals(params.path("threadId").textValue())
        && turn.equals(params.path("turnId").textValue())) {
      switch (event.path("method").asText()) {
        case "thread/tokenUsage/updated" -> {
          final JsonNode counters = params.path("tokenUsage");
          usage.update(counters);
          context = CodexContext.read(counters);
        }
        case "item/started" -> start(params.path("item"));
        case "item/agentMessage/delta" -> delta(params);
        case "item/completed" -> complete(params.path("item"));
        default -> { }
      }
    }
  }

  private static boolean eligible(JsonNode item) {
    final String phase = item.path("phase").asText("");
    return phase.isEmpty() || "final_answer".equals(phase);
  }

  private void start(JsonNode item) {
    progress.command(item, "item.started");
    final String id = item.path("id").textValue();
    if (!"agentMessage".equals(item.path("type").textValue()) || id == null || id.isBlank()) {
      return;
    }
    if (eligible(item)) {
      active = id;
    } else if ("commentary".equals(item.path("phase").textValue())) {
      commentary = id;
    }
  }

  private void delta(JsonNode params) {
    if (active != null && active.equals(params.path("itemId").textValue())
        && params.path("delta").isTextual()) {
      listener.append(active, params.path("delta").textValue());
    }
  }

  private void complete(JsonNode item) {
    progress.command(item, "item.completed");
    tools.completed(item);
    media.ifPresent(collector -> collector.completed(thread, item));
    final String id = item.path("id").textValue();
    final String text = item.path("text").textValue();
    if (!"agentMessage".equals(item.path("type").textValue()) || id == null || text == null) {
      return;
    }
    if (id.equals(commentary)) {
      commentary = null;
      if ("commentary".equals(item.path("phase").textValue())) {
        report(text);
      }
    } else if (id.equals(active) && eligible(item)) {
      active = null;
      if (!report(text)) {
        response = text;
      }
    }
  }

  private boolean report(String text) {
    try {
      if (text.length() > 4096) {
        return false;
      }
      final JsonNode item = reader.readTree(text);
      if (item != null && item.isObject() && item.size() == 1 && item.has("reply")) {
        final String reply = item.path("reply").textValue();
        if (reply != null && !reply.isBlank() && reply.length() <= 1000
            && reply.codePoints().noneMatch(Character::isISOControl)) {
          listener.reply(reply);
        }
        return true;
      }
      return progress.report(item);
    } catch (final IOException ignored) {
      // Non-progress text is validated separately as a complete response.
      return false;
    }
  }
}
