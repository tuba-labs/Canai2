package org.tubalabs.canai.board.prompts.context;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLGenerator;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import org.tubalabs.canai.tools.RepositoryYaml;

final class PromptYaml {
  static final JsonNodeFactory NODES = JsonNodeFactory.instance;
  static final YAMLMapper YAML = RepositoryYaml.builder()
      .defaultPropertyInclusion(JsonInclude.Value.construct(
          JsonInclude.Include.ALWAYS, JsonInclude.Include.ALWAYS))
      .disable(YAMLGenerator.Feature.SPLIT_LINES)
      .enable(YAMLGenerator.Feature.LITERAL_BLOCK_STYLE).build();

  private PromptYaml() {
  }

  private static ObjectNode named(String name, JsonNode value) {
    return NODES.objectNode().set(name, value);
  }

  static String render(String name, JsonNode value) {
    final JsonNode block = switch (name) {
      case "interview" -> named("interviewRounds", value);
      case "ticketCategories" -> named("categories", value);
      case "comments", "productKnowledge", "lessons", "memories", "testResults", "operation",
          "allCategories", "repository", "attachments" ->
          named(name, value);
      default -> value;
    };
    if (block.isValueNode()) {
      return block.asText();
    }
    try {
      return YAML.writeValueAsString(block);
    } catch (final JsonProcessingException e) {
      throw new IllegalStateException("Could not serialize prompt context.", e);
    }
  }

  static String age(OffsetDateTime timestamp, Instant now) {
    final long seconds = Math.max(0, Duration.between(timestamp.toInstant(), now).getSeconds());
    if (seconds >= 86400) {
      return quantity(seconds / 86400, "day");
    }
    if (seconds >= 3600) {
      return quantity(seconds / 3600, "hour");
    }
    if (seconds >= 60) {
      return quantity(seconds / 60, "minute");
    }
    return quantity(seconds, "second");
  }

  private static String quantity(long value, String unit) {
    return value + " " + unit + (value == 1 ? "" : "s");
  }
}
