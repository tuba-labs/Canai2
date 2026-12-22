package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MappingIterator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** Use the exchange's local tool events, including after reattachment to an older agent. */
final class CodexTestingOutage {
  private CodexTestingOutage() {
  }

  static boolean confirmed(Path stdout, ObjectMapper mapper) {
    final ObjectReader reader = mapper.readerFor(JsonNode.class)
        .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
    try (final InputStream input = Files.newInputStream(stdout, LinkOption.NOFOLLOW_LINKS);
         final MappingIterator<JsonNode> events = reader.readValues(input)) {
      boolean unavailable = false;
      boolean completed = false;
      while (events.hasNextValue()) {
        final JsonNode event = events.nextValue();
        if (event == null || !event.isObject()) {
          return false;
        }
        final String type = event.path("type").asText();
        completed = "turn.completed".equals(type);
        if (type.equals("turn.started")) {
          unavailable = false;
        } else if (type.equals("item.started") || type.equals("item.completed")) {
          final JsonNode item = event.path("item");
          if (!"agent_message".equals(item.path("type").asText())) {
            unavailable = type.equals("item.completed") && unavailable(item);
          }
        }
      }
      return completed && unavailable;
    } catch (final IOException missingEvidence) {
      return false;
    }
  }

  private static boolean unavailable(JsonNode item) {
    final String tool = item.path("tool").asText();
    final JsonNode content = item.path("result").path("content");
    return "mcp_tool_call".equals(item.path("type").asText())
        && "canai".equals(item.path("server").asText())
        && ("refresh_testing".equals(tool) || "publish_testing".equals(tool))
        && "failed".equals(item.path("status").asText())
        && content.size() == 1 && "text".equals(content.path(0).path("type").asText())
        && "UNAVAILABLE".equals(content.path(0).path("text").asText());
  }
}
