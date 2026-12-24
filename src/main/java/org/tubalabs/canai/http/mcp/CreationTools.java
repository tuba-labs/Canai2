package org.tubalabs.canai.http.mcp;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.CreationSession;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;

@Component
final class CreationTools implements BoardToolSet {
  private static final JsonMapper JSON = JsonMapper.builder()
      .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
      .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
      .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
          DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES).build();

  @Override
  public List<BoardTool> tools(BoardBaseDbo board) {
    final Map<String, Object> number = Map.of("type", "integer", "minimum", 1);
    return List.of(tool(board, "inspect_creation",
        "Read remaining limit and up to 25 entries per list (registered, eligible, edits) "
            + "starting at first (one-based).",
        schema(Map.of("first", number))));
  }

  private static Map<String, Object> schema(Map<String, Object> fields) {
    return Map.of("type", "object", "properties", fields, "additionalProperties", false,
        "required", List.copyOf(fields.keySet()));
  }

  private static BoardTool tool(BoardBaseDbo board, String name, String help,
      Map<String, Object> schema) {
    final Tool tool = Tool.builder(name, schema).description(help)
        .annotations(ToolAnnotations.builder().readOnlyHint(true)
            .destructiveHint(false)
            .openWorldHint(false).build()).build();
    return new BoardTool(tool, BoardTool.Access.CREATION, (context, request) ->
        call(board, context, name, request.arguments()));
  }

  static Optional<CreationSession> session(McpTransportContext context, String name) {
    return BoardMcpController.scope(context)
        .filter(scope -> scope.origin() == Origin.MANAGED && scope.expires().isAfter(Instant.now()))
        .flatMap(scope -> scope.creation().filter(owner -> owner.permits(scope.board(), name)));
  }

  private static CallToolResult call(BoardBaseDbo board, McpTransportContext context,
      String name, Map<String, Object> args) {
    final Optional<CreationSession> session = session(context, name)
        .filter(owner -> owner.permits(board, name));
    if (session.isEmpty()) {
      return error("NOT_AUTHORIZED");
    }
    try {
      final int first = JSON.convertValue(args.get("first"), Integer.class);
      final String page = AgentJson.encode(session.get().inspect(board, first));
      return CallToolResult.builder().addTextContent(page).build();
    } catch (final InvestigationConflict e) {
      return error(e.getMessage());
    } catch (final IllegalArgumentException | NullPointerException e) {
      return error("Check the first entry number.");
    } catch (final IOException | TicketStorageException e) {
      return error("Storage unavailable. Check coverage before retrying.");
    }
  }

  private static CallToolResult error(String message) {
    return CallToolResult.builder().isError(true).addTextContent(message).build();
  }
}
