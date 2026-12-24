package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.schema.JsonSchemaValidator;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.util.ToolInputValidator;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;
import org.tubalabs.canai.http.mcp.AgentBoardMBean.Request;

/** The local agent owns the credential and run. Only its authenticated scope crosses JMX. */
record ManagedToolContext(Request request, Optional<UUID> exchange) implements McpTransportContext {
  // Only a handler that has not started work can ask the relay to wait for reattachment.
  static final CallToolResult WAITING = CallToolResult.builder().isError(true).build();

  @Override
  public Object get(String key) {
    return BoardMcpController.SCOPE.equals(key)
        ? new Scope(request.board(), request.revision(), Instant.MAX, Origin.MANAGED,
            Optional.empty(), exchange, Optional.empty()) : null;
  }

  String invoke(BoardTool tool, JsonSchemaValidator validator) {
    final CallToolResult invalid = ToolInputValidator.validate(tool.definition(),
        request.arguments(), true, validator);
    final CallToolResult result = invalid == null
        ? tool.handler().apply(this, request.call()) : invalid;
    return result == WAITING ? "" : AgentJson.encode(result);
  }
}
