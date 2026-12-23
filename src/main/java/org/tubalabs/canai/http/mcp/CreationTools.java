package org.tubalabs.canai.http.mcp;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import org.tubalabs.canai.board.investigation.CreationBatch;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.PlanOperationDbo;
import org.tubalabs.canai.board.ticket.BacklogChange;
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
    final Map<String, Object> text = Map.of("type", "string", "pattern", "\\S");
    final Map<String, Object> number = Map.of("type", "integer", "minimum", 1);
    final Map<String, Object> work = schema(Map.of(
        "type", Map.of("type", "string", "enum", List.of(
            "IMPLEMENTATION", "MICRO_IMPLEMENTATION", "TEST_FEATURE", "MAINTENANCE", "YOLO")),
        "scope", Map.of("type", "string", "enum", List.of("", "READ_ONLY", "REPOSITORY",
            "LOCAL_FILESYSTEM", "HOST", "ADMINISTRATOR", "CODEBASE_MEMORY")),
        "resource", Map.of("type", "string", "maxLength", 1024)));
    final Map<String, Object> fields = Map.of("number", number, "title", text,
        "work", work,
        "text", text, "goals", Map.of("type", "array", "items", text, "minItems", 1),
        "categories", Map.of("type", "array", "items", text),
        "attachmentIds", Map.of("type", "array", "items", text, "uniqueItems", true),
        "dependsOn", Map.of("type", "array", "items", number, "uniqueItems", true),
        "dependsOnTicketIds", Map.of("type", "array", "uniqueItems", true,
            "items", Map.of("type", "string", "pattern", "^CA-[0-9]{6}-[A-HJ-NP-Z2-9]{6}$")),
        "templateValues", Map.of("type", "object", "additionalProperties", Map.of("type", "string"),
            "description", "Values by name for this ticket. Use empty strings for unknowns."));
    final Map<String, Object> ticket = Map.of("type", "object", "properties", fields,
        "additionalProperties", false, "required",
        fields.keySet().stream().filter(key -> !key.equals("templateValues")).toList());
    return List.of(tool(board, "inspect_creation", true,
        "Read remaining limit and up to 25 entries per list (registered, eligible, edits) "
            + "starting at first (one-based).",
        schema(Map.of("first", number))),
        tool(board, "edit_backlog_ticket", false,
            "Apply one combined edit per eligible ticket. Use empty priority or [] to preserve "
                + "fields. Each attempted ticket consumes one slot. Identical retries return "
                + "the recorded result. Only approved values and links are allowed.",
            schema(Map.of("ticket", text,
                "priority", ProposalTools.choices("", "LOW", "MEDIUM", "HIGH", "EMERGENCY"),
                "addCategories", ProposalTools.array(text),
                "removeCategories", ProposalTools.array(text),
                "addDependencies", ProposalTools.array(text),
                "removeDependencies", ProposalTools.array(text)))),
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
        .annotations(ToolAnnotations.builder().readOnlyHint(read)
            .destructiveHint(name.equals("edit_backlog_ticket"))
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
      if (name.equals("edit_backlog_ticket")) {
        final BacklogChange change = JSON.convertValue(args, BacklogChange.class);
        final PlanOperationDbo result = session.get().edit(board, change);
        return CallToolResult.builder().addTextContent(AgentJson.encode(result)).build();
      }
      if (name.equals("inspect_creation")) {
        final int first = JSON.convertValue(args.get("first"), Integer.class);
        final String page = AgentJson.encode(session.get().inspect(board, first));
        return CallToolResult.builder().addTextContent(page).build();
      }
      final ObjectNode batch = JSON.valueToTree(args);
      // Default only the optional bindings. Keep strict decoding of every other batch field.
      batch.path("tickets").forEach(ticket -> {
        if (ticket instanceof ObjectNode item && !item.has("templateValues")) {
          item.putObject("templateValues");
        }
      });
      session.get().submit(board, JSON.convertValue(batch, CreationBatch.class));
      return CallToolResult.builder().addTextContent("ACCEPTED. End this turn.").build();
    } catch (final InvestigationConflict e) {
      return error(e.getMessage());
    } catch (final IllegalArgumentException | NullPointerException e) {
      return error("Check batch size, next number, fields, attachments, earlier numbers"
          + " and full approved prerequisite IDs.");
    } catch (final IOException | TicketStorageException e) {
      return error("Storage unavailable. Check coverage before retrying.");
    }
  }

  private static CallToolResult error(String message) {
    return CallToolResult.builder().isError(true).addTextContent(message).build();
  }
}
