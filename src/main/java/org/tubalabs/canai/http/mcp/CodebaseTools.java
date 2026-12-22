package org.tubalabs.canai.http.mcp;

import com.fasterxml.jackson.databind.node.ObjectNode;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.codebase.CodebaseMemory;
import org.tubalabs.canai.app.codebase.GraphQuery;

@Component
@RequiredArgsConstructor
class CodebaseTools implements BoardToolSet {
  static final Tool DEFINITION = Tool.builder("codebase_memory", Map.<String, Object>of(
      "type", "object", "additionalProperties", false, "required", List.of("mode"),
      "properties", Map.of("mode", Map.of("type", "string", "enum", GraphQuery.MODES),
          "symbol", Map.of("type", "string", "maxLength", 200))))
      .description("Read this board's indexed testing revision. Use status, symbols (partial name),"
          + " callers, dependencies or affected (direct incoming relationships) with an exact"
          + " name or qualified symbol. Supporting evidence only. Verify source and inspect"
          + " ticket changes directly. Continue normally if unavailable.")
      .annotations(ToolAnnotations.builder().readOnlyHint(true).destructiveHint(false)
          .openWorldHint(false).idempotentHint(true).build()).build();
  private final CodebaseMemory memory;

  @Override
  public List<BoardTool> tools(BoardBaseDbo board) {
    return List.of(new BoardTool(DEFINITION, BoardTool.Access.AUTHENTICATED,
        (context, request) -> call(board, request.arguments())));
  }

  CallToolResult call(BoardBaseDbo board, Map<String, Object> input) {
    try {
      if (input == null || !(input.get("mode") instanceof String mode)
          || !List.of("mode", "symbol").containsAll(input.keySet())) {
        return error("INVALID_INPUT");
      }
      final GraphQuery query = new GraphQuery(mode, (String) input.getOrDefault("symbol", ""));
      final ObjectNode result = memory.query(board, query);
      return CallToolResult.builder().isError(false).structuredContent(result)
          .addTextContent(result.toString()).build();
    } catch (final IllegalArgumentException | ClassCastException invalid) {
      return error("INVALID_INPUT");
    } catch (final IOException | RuntimeException unavailable) {
      return error("No current index. Continue with direct source inspection.");
    }
  }

  private static CallToolResult error(String message) {
    return CallToolResult.builder().isError(true).addTextContent(message).build();
  }
}
