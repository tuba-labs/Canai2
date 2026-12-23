package org.tubalabs.canai.http.mcp;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.CreationSession;
import org.tubalabs.canai.board.investigation.CreationBatch;
import org.tubalabs.canai.board.investigation.InvestigationConflict;

@Component
final class CreationTools implements BoardToolSet {
  private static final JsonMapper JSON = JsonMapper.builder()
      .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
      .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
      .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
          DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES).build();

  @Override
  public List<BoardTool> tools(BoardBaseDbo board) {
    final Map<String, Object> text = Map.of("type", "string", "pattern", "\\S");
    final Map<String, Object> number = Map.of("type", "integer", "minimum", 1);
    final Map<String, Object> work = schema(Map.of(
        "type", Map.of("type", "string", "enum", List.of(
            "IMPLEMENTATION", "MICRO_IMPLEMENTATION", "MAINTENANCE", "YOLO")),
        "scope", Map.of("type", "string", "enum", List.of("", "READ_ONLY", "REPOSITORY",
            "LOCAL_FILESYSTEM", "HOST", "ADMINISTRATOR", "CODEBASE_MEMORY")),
        "resource", Map.of("type", "string", "maxLength", 1024)));
    final Map<String, Object> ticket = schema(Map.of("number", number, "title", text,
        "work", work,
        "text", text, "goals", Map.of("type", "array", "items", text, "minItems", 1),
        "categories", Map.of("type", "array", "items", text),
        "attachmentIds", Map.of("type", "array", "items", text, "uniqueItems", true),
        "dependsOn", Map.of("type", "array", "items", number, "uniqueItems", true),
        "dependsOnTicketIds", Map.of("type", "array", "uniqueItems", true,
            "items", Map.of("type", "string", "pattern", "^CA-[0-9]{6}-[A-HJ-NP-Z2-9]{6}$"))));
    return List.of(tool(board, "inspect_creation", true,
        "Read coverage and up to 25 registered tickets starting at first (one-based).",
        schema(Map.of("first", number))),
        tool(board, "submit_ticket_batch", false,
            "Stage the next 1–25 tickets. Use distinct earlier absolute numbers in dependsOn. "
                + "Use exactly the approved dependsOnTicketIds per number and title, else []. "
                + "Summarize remaining work. Set complete only after covering the entire order.",
            schema(Map.of("tickets", Map.of("type", "array", "items", ticket,
                    "minItems", 1, "maxItems", CreationBatch.SIZE),
                "remaining", Map.of("type", "string", "maxLength", 2000),
                "complete", Map.of("type", "boolean")))));
  }

  private static Map<String, Object> schema(Map<String, Object> fields) {
    return Map.of("type", "object", "properties", fields, "additionalProperties", false,
        "required", List.copyOf(fields.keySet()));
  }

  private static BoardTool tool(BoardBaseDbo board, String name, boolean read, String help,
      Map<String, Object> schema) {
    final Tool tool = Tool.builder(name, schema).description(help)
        .annotations(ToolAnnotations.builder().readOnlyHint(read).destructiveHint(false)
            .openWorldHint(false).build()).build();
    return new BoardTool(tool, BoardTool.Access.CREATION, (context, request) ->
        call(board, context, read, request.arguments()));
  }

  private static CallToolResult call(BoardBaseDbo board, McpTransportContext context,
      boolean read, Map<String, Object> args) {
    final Optional<CreationSession> session = BoardMcpController.scope(context)
        .filter(scope -> scope.board().equals(board)).flatMap(Scope::creation)
        .filter(owner -> owner.available(board));
    if (session.isEmpty()) {
      return error("NOT_AUTHORIZED");
    }
    try {
      if (read) {
        final int first = JSON.convertValue(args.get("first"), Integer.class);
        final String page = JSON.writeValueAsString(session.get().inspect(board, first));
        return CallToolResult.builder().addTextContent(page).build();
      }
      session.get().submit(board, JSON.convertValue(args, CreationBatch.class));
      return CallToolResult.builder().addTextContent("ACCEPTED. End this turn.").build();
    } catch (final InvestigationConflict e) {
      return error(e.getMessage());
    } catch (final IllegalArgumentException | NullPointerException e) {
      return error("Check batch size, next number, fields, attachments, earlier numbers"
          + " and full approved prerequisite IDs.");
    } catch (final IOException e) {
      return error("Storage unavailable. Check coverage before retrying.");
    }
  }

  private static CallToolResult error(String message) {
    return CallToolResult.builder().isError(true).addTextContent(message).build();
  }
}
