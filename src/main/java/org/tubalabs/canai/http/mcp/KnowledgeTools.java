package org.tubalabs.canai.http.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;

@Component
@RequiredArgsConstructor
final class KnowledgeTools implements BoardToolSet {
  private static final ObjectMapper JSON = new ObjectMapper();
  private final BoardMemoryManager knowledge;

  @Override
  public List<BoardTool> tools(BoardBaseDbo board) {
    return Arrays.stream(KnowledgeTool.values()).map(tool ->
        new BoardTool(tool.definition(), BoardTool.Access.AUTHENTICATED,
            (context, request) -> call(board, tool, request.arguments(),
                BoardMcpController.scope(context).flatMap(Scope::revision).orElse("")))).toList();
  }

  CallToolResult call(BoardBaseDbo board, KnowledgeTool tool, Map<String, Object> input,
      String bound) {
    try {
      if (knowledge.disabled(board)) {
        return error("KNOWLEDGE_DISABLED");
      }
      final Map<String, Object> args = input == null ? Map.of() : input;
      if (!tool.properties().keySet().containsAll(args.keySet())) {
        return error("INVALID_INPUT");
      }
      final String requested = (String) args.getOrDefault("revision", "");
      final String pin = Optional.ofNullable(bound).filter(value -> !value.isEmpty())
          .orElse(requested);
      if (!requested.isEmpty() && !pin.equals(requested)) {
        return error("REVISION_UNAVAILABLE");
      }
      final KnowledgeVersion version = pin.isEmpty() ? knowledge.current(board)
          : knowledge.revision(board, pin);
      final ObjectNode result = JSON.createObjectNode().put("revision", version.revision());
      if (tool == KnowledgeTool.LIST_CATEGORIES) {
        final ArrayNode categories = result.putArray("categories");
        version.categories().forEach(categories::add);
      } else if (tool == KnowledgeTool.SEARCH_KNOWLEDGE) {
        new KnowledgeResults(version).search(result, args);
      } else if (!new KnowledgeResults(version).lookup(result, tool, args,
          knowledge.attachments(board))) {
        return error("NOT_FOUND");
      }
      return CallToolResult.builder().isError(false).structuredContent(result)
          .addTextContent(JSON.writeValueAsString(result)).build();
    } catch (final IllegalArgumentException | ClassCastException e) {
      return error("INVALID_INPUT");
    } catch (final IOException | RuntimeException e) {
      return error("REVISION_UNAVAILABLE");
    }
  }

  private static CallToolResult error(String message) {
    return CallToolResult.builder().isError(true).addTextContent(message).build();
  }
}
