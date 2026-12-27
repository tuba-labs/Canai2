package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.integration.ai.ToolApproval;

/** Bind both one-shot responses to the original RPC. The browser only chooses between them. */
record CodexConfirmation(JsonNode id, String item, ToolApproval prompt,
                         Map<String, ?> accept, Map<String, ?> decline) {
  static CodexConfirmation mcp(JsonNode request, Map<String, JsonNode> calls) {
    final JsonNode params = request.path("params");
    final String item = params.path("itemId").asText("");
    final JsonNode call = calls.get(item);
    return switch (request.path("method").asText()) {
      case "item/tool/requestUserInput", "tool/requestUserInput" ->
          connector(request.get("id"), params, item, call);
      case "mcpServer/elicitation/request" -> form(request.get("id"), params, calls);
      default -> null;
    };
  }

  private static CodexConfirmation connector(JsonNode id, JsonNode params, String item,
      JsonNode call) {
    final JsonNode questions = params.path("questions");
    final JsonNode choice = questions.path(0);
    final String key = choice.path("id").asText("");
    final String action = choice.path("question").asText("");
    final boolean approval = key.startsWith("mcp_tool_call_approval_");
    if (questions.size() != 1 || key.isBlank() || action.isBlank() || item.isBlank()
        || call == null && !approval || key.startsWith("codex-mcp-conversation-grant-")
        || choice.path("isSecret").asBoolean() || choice.path("isOther").asBoolean()) {
      return null;
    }
    final String yes = label(choice, Set.of("Accept", "Allow once", "Approve once", "Allow"));
    final String no = label(choice, Set.of("Decline", "Deny", "Cancel"));
    if (yes.isEmpty() || no.isEmpty()) {
      return null;
    }
    final String tool = call == null ? "MCP tool"
        : call.path("server").asText() + " · " + call.path("tool").asText();
    final JsonNode context = call == null ? params : call;
    return new CodexConfirmation(id, item,
        prompt(tool, action, params, choice, params.path("_meta"), context,
            context.path("arguments")),
        answer(key, yes), answer(key, no));
  }

  private static Map<String, ?> answer(String key, String choice) {
    return Map.of("answers", Map.of(key, Map.of("answers", List.of(choice))));
  }

  private static String label(JsonNode choice, Set<String> names) {
    for (final JsonNode option : choice.path("options")) {
      final String label = option.path("label").asText("");
      if (names.contains(label)) {
        return label;
      }
    }
    return "";
  }

  private static CodexConfirmation form(JsonNode id, JsonNode params, Map<String, JsonNode> calls) {
    final String server = params.path("serverName").asText("");
    final String message = params.path("message").asText("");
    final JsonNode schema = params.path("requestedSchema");
    final JsonNode fields = schema.path("properties");
    if (!Set.of("form", "openaiForm").contains(params.path("mode").asText("form"))
        || server.isBlank() || message.isBlank() || !"object".equals(schema.path("type").asText())
        || !fields.isObject() || fields.size() > 1) {
      return null;
    }
    final String field = fields.isEmpty() ? "" : fields.fieldNames().next();
    if (!fields.isEmpty() && (!Set.of("confirm", "approve", "allow", "accept").contains(field)
        || !"boolean".equals(fields.path(field).path("type").asText()))) {
      return null;
    }
    final List<JsonNode> matching = calls.values().stream()
        .filter(call -> server.equals(call.path("server").asText())).toList();
    final JsonNode call = matching.size() == 1 ? matching.getFirst() : params;
    final JsonNode meta = params.path("_meta");
    if (meta.path("codex_conversation_grant").asBoolean(false)) {
      return null;
    }
    final String name = meta.path("tool_name").asText(call.path("tool").asText(""));
    final String source = meta.path("connector_name").asText(server);
    final String tool = name.isBlank() ? source : source + " · " + name;
    final String description = fields.path(field).path("description").asText("");
    return new CodexConfirmation(id, call.path("id").asText(""),
        prompt(tool, message + (description.isBlank() ? "" : "\n" + description),
            params, meta, meta.path("tool_params"), call, call.path("arguments"), schema,
            fields.path(field)),
        Map.of("action", "accept", "content", field.isEmpty() ? Map.of() : Map.of(field, true)),
        Map.of("action", "decline"));
  }

  private static ToolApproval prompt(String tool, String action, JsonNode... sources) {
    for (final JsonNode source : sources) {
      for (final String key : List.of("cost", "estimatedCost", "estimated_cost", "price",
          "credits")) {
        final JsonNode cost = source.path(key);
        if (!cost.isMissingNode() && !cost.isNull()) {
          return new ToolApproval(UUID.randomUUID(), safe(tool), safe(action),
              safe(cost.isContainerNode() ? cost.toString() : cost.asText())
                  + ("credits".equals(key) ? " credits" : ""));
        }
      }
    }
    return new ToolApproval(UUID.randomUUID(), safe(tool), safe(action), "");
  }

  private static String safe(String value) {
    return EvidenceText.safe(value.replaceAll("(?i)https?://\\S+", "[link]"));
  }
}
