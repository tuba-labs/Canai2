package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.HarnessInteraction;
import org.tubalabs.canai.integration.ai.HarnessInteraction.Input;
import org.tubalabs.canai.integration.ai.HarnessInteraction.Output;
import org.tubalabs.canai.integration.ai.HarnessInteraction.Subscription;

/** Keep the provider stream open while Canai interprets requests and supplies replies. */
final class CodexExchange implements AutoCloseable {
  private final CodexStdio rpc;
  private final HarnessInteraction interaction;
  private final String thread;
  private final String turn;
  private final Object delivery = new Object();
  private JsonNode state;
  private Map<UUID, JsonNode> pending = Map.of();
  private volatile boolean closed;

  CodexExchange(CodexStdio rpc, HarnessInteraction interaction, UUID thread, String turn) {
    this.rpc = rpc;
    this.interaction = interaction;
    this.thread = thread.toString();
    this.turn = turn;
    state = interaction.setup().initial();
  }

  boolean request(JsonNode message) {
    final Map<UUID, JsonNode> current;
    synchronized (this) {
      if (closed) {
        return true;
      }
      final Map<UUID, JsonNode> previous = pending;
      if (!exchange(new Input(thread, turn, state, message, null, false))) {
        return false;
      }
      if (previous.equals(pending)) {
        return true;
      }
      current = pending;
    }
    interaction.publish().accept(current, this::decide);
    return true;
  }

  void observe(JsonNode event) {
    final String method = event.path("method").asText();
    final Subscription subscription = interaction.setup().notifications().get(method);
    final JsonNode item = event.path("params").path("item");
    if (subscription == null || !subscription.itemTypes().isEmpty()
        && !subscription.itemTypes().contains(item.path("type").asText())) {
      return;
    }
    if (subscription.identityOnly()) {
      final ObjectNode header = JsonNodeFactory.instance.objectNode().put("method", method);
      final JsonNode params = event.path("params");
      final ObjectNode scope = header.putObject("params");
      scope.set("threadId", params.get("threadId"));
      scope.set("turnId", params.get("turnId"));
      scope.putObject("item").put("type", item.path("type").asText())
          .put("id", item.path("id").asText());
      request(header);
    } else {
      request(event);
    }
  }

  private synchronized boolean decide(UUID key, boolean allow) {
    // Only the reader publishes snapshots. Both consumers retire the chosen key immediately.
    return !closed && pending.containsKey(key)
        && exchange(new Input(thread, turn, state, null, key, allow));
  }

  private boolean exchange(Input input) {
    final Output output = interaction.exchange().apply(input);
    synchronized (delivery) {
      if (closed) {
        return input.decision() == null;
      }
      state = output.state();
      pending = output.prompts();
      if (!output.reply().isEmpty()) {
        try {
          rpc.write(output.reply());
        } catch (final IOException failure) {
          throw new AgentException("Provider reply delivery unconfirmed.", failure);
        }
      }
      return output.handled();
    }
  }

  @Override
  public void close() {
    // Stop must never wait for an application to take ownership during a handover.
    synchronized (delivery) {
      closed = true;
    }
    interaction.publish().accept(Map.of(), (key, allow) -> false);
  }
}
