package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.RepositoryBaseline;

/** Setup only. Neither the task prompt nor a turn/start is sent to this server. */
final class RepositorySession {
  private final CodexStdio rpc;
  private int sequence;

  RepositorySession(Process process, ObjectMapper json) {
    rpc = new CodexStdio(process, json);
  }

  JsonNode create(Path cwd, EngineChoice choice, Optional<RepositoryBaseline> parent,
      String text) throws IOException {
    call("initialize", Map.of("clientInfo", Map.of("name", "canai", "version", "1")));
    rpc.write(Map.of("method", "initialized", "params", Map.of()));
    final Map<String, Object> params = new HashMap<>();
    params.put("cwd", cwd.toString());
    if (choice.mode() != null) {
      params.put("model", choice.mode().modelName());
    }
    params.put("sandbox", "read-only");
    params.put("approvalPolicy", "never");
    params.put("config", Map.of("project_doc_max_bytes", 0, "skills.include_instructions", false,
        "developer_instructions", "", "features.plugins", false, "features.hooks", false,
        "features.memories", false, "features.apps", false, "mcp_servers", Map.of()));
    parent.ifPresent(value -> params.put("threadId", value.id().toString()));
    final JsonNode result = call(parent.isPresent() ? "thread/fork" : "thread/start", params);
    final JsonNode thread = result.path("thread");
    final String id = thread.path("id").asText();
    final String from = parent.map(value -> value.id().toString()).orElse("");
    final String model = result.path("model").asText("");
    if (!UUID.fromString(id).toString().equals(id) || new UUID(0, 0).toString().equals(id)
        || id.equals(from) || !from.equals(thread.path("forkedFromId").asText(""))
        || !cwd.equals(Path.of(result.path("cwd").asText()))
        || model.isBlank() || choice.mode() != null && !choice.mode().modelName().equals(model)
        || parent.isPresent() && !model.equals(parent.get().model())
        || !result.path("approvalPolicy").asText().equals("never")
        || !result.path("sandbox").path("type").asText().equals("readOnly")
        || result.path("sandbox").path("networkAccess").asBoolean(true)
        || !thread.path("turns").isArray() || !thread.path("turns").isEmpty()) {
      throw new IOException("Unsafe repository conversation.");
    }
    call("thread/inject_items", Map.of("threadId", id, "items", List.of(Map.of(
        "type", "message", "role", "user",
        "content", List.of(Map.of("type", "input_text", "text", text))))));
    return result;
  }

  private JsonNode call(String method, Map<String, ?> params) throws IOException {
    rpc.write(Map.of("id", ++sequence, "method", method, "params", params));
    while (true) {
      final JsonNode reply = rpc.next();
      if (reply.path("id").asInt() == sequence) {
        if (!reply.path("result").isObject()) {
          throw new IOException("Repository setup rejected.");
        }
        return reply.get("result");
      }
    }
  }
}
