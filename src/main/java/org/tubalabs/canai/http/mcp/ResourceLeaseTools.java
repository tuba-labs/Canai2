package org.tubalabs.canai.http.mcp;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpServer.StatelessSyncSpecification;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;

@Component
final class ResourceLeaseTools implements BoardToolSet {
  private static final int MAX_REASON = 256;
  private static final String ACQUIRE = "acquire_resource_lease";
  private static final String RELEASE = "release_resource_lease";

  @Override
  public void register(StatelessSyncSpecification server, BoardBaseDbo board) {
    server.addToolFilter((context, tool) ->
        !(ACQUIRE.equals(tool.name()) || RELEASE.equals(tool.name())) || run(context).isPresent());
    server.toolCall(tool(ACQUIRE, "Wait for permission to start one resource-intensive operation.",
        "reason", Map.of("type", "string", "minLength", 1, "maxLength", MAX_REASON)),
        (context, request) -> run(context).map(owner -> acquire(owner, request.arguments()))
            .orElseGet(() -> error("NOT_AUTHORIZED")));
    server.toolCall(tool(RELEASE, "Release this run's lease after the operation stops.",
        "leaseId", Map.of("type", "string", "format", "uuid")),
        (context, request) -> run(context).map(owner -> release(owner, request.arguments()))
            .orElseGet(() -> error("NOT_AUTHORIZED")));
  }

  private static Optional<Run> run(McpTransportContext context) {
    return BoardMcpController.scope(context).flatMap(Scope::run).filter(Run::available);
  }

  private static Tool tool(String name, String description, String field,
      Map<String, Object> type) {
    return Tool.builder(name, Map.<String, Object>of(
        "type", "object", "properties", Map.of(field, type), "additionalProperties", false,
        "required", List.of(field))).description(description)
        .annotations(ToolAnnotations.builder().readOnlyHint(false).destructiveHint(false)
            .idempotentHint(true).openWorldHint(false).build()).build();
  }

  private static CallToolResult acquire(Run run, Map<String, Object> args) {
    if (args == null || args.size() != 1 || !(args.get("reason") instanceof String reason)
        || reason.isBlank() || reason.length() > MAX_REASON) {
      return error("INVALID_INPUT");
    }
    try {
      return run.acquire().map(id -> success(JsonNodeFactory.instance.objectNode()
              .put("granted", true).put("leaseId", id.toString())))
          .orElseGet(() -> error(run.available() ? "RESOURCE_LEASE_TIMEOUT" : "RUN_CLOSED"));
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      return error("INTERRUPTED_RETRY_ONCE");
    }
  }

  private static CallToolResult release(Run run, Map<String, Object> args) {
    if (args == null || args.size() != 1 || !(args.get("leaseId") instanceof String id)
        || !id.matches("(?i)[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}")) {
      return error("INVALID_INPUT");
    }
    return run.release(UUID.fromString(id))
        ? success(JsonNodeFactory.instance.objectNode().put("released", true))
        : error("LEASE_NOT_OWNED");
  }

  private static CallToolResult success(ObjectNode result) {
    return CallToolResult.builder().isError(false).structuredContent(result)
        .addTextContent(result.toString()).build();
  }

  private static CallToolResult error(String message) {
    return CallToolResult.builder().isError(true).addTextContent(message).build();
  }
}
