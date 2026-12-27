package org.tubalabs.canai.integration.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** Application-supplied settings and a side-effect-free callback for a live provider session. */
public record HarnessInteraction(Setup setup, Function<Input, Output> exchange,
    BiConsumer<Map<UUID, JsonNode>, ToolApproval.Decision> publish) {

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record Setup(ObjectNode capabilities, ObjectNode settings,
                      Map<String, Subscription> notifications, JsonNode initial) {
  }

  /** An empty type filter subscribes to the entire method. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record Subscription(Set<String> itemTypes, boolean identityOnly) {
  }

  /** The agent carries application state in memory across owner changes. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record Input(String thread, String turn, JsonNode state, JsonNode event,
                      UUID decision, boolean allow) {
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record Output(JsonNode state, Map<UUID, JsonNode> prompts, Map<String, ?> reply,
                       boolean handled) {
  }
}
