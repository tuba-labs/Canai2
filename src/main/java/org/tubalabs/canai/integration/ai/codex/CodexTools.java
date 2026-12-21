package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.integration.ai.RunCounters;

/** Count terminal tool items only. Canai's authenticated server owns its MCP counters. */
@RequiredArgsConstructor
final class CodexTools {
  private final RunCounters counters;

  void completed(JsonNode item) {
    final String id = item.path("id").textValue();
    final boolean failed = "failed".equals(item.path("status").asText())
        || item.path("exit_code").asInt(0) != 0 || item.path("exitCode").asInt(0) != 0
        || item.hasNonNull("error") || item.path("result").path("isError").asBoolean();
    switch (item.path("type").asText()) {
      case "command_execution", "commandExecution" -> counters.tool(id, "Shell", failed);
      case "file_change", "fileChange" -> counters.tool(id, "Apply_patch", failed);
      case "web_search", "webSearch" -> counters.tool(id, "Web_search", failed);
      case "image_view", "imageView" -> counters.tool(id, "View_image", failed);
      case "collab_tool_call", "collabAgentToolCall", "dynamicToolCall" ->
          counters.tool(id, item.path("tool").textValue(), failed);
      case "mcp_tool_call", "mcpToolCall" -> {
        final String server = item.path("server").textValue();
        final String tool = item.path("tool").textValue();
        if (server != null && tool != null && !"canai".equals(server)) {
          counters.tool(id, server + "." + tool, failed);
        }
      }
      default -> { }
    }
  }
}
