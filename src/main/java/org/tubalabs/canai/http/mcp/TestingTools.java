package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.ticket.execution.SubtaskCommand;
import org.tubalabs.canai.app.ticket.execution.TestingOperations;

@Component
record TestingTools(TestingOperations operations) implements BoardToolSet {
  record Call(BoardBaseDbo board, UUID exchange, Optional<String> source,
              Optional<String> target, List<String> reviewedFiles, List<?> goalResults,
              Optional<SubtaskCommand> subtask) {
    Call(BoardBaseDbo board, UUID exchange, Optional<String> source, Optional<String> target,
        List<String> reviewedFiles, List<?> goalResults) {
      this(board, exchange, source, target, reviewedFiles, goalResults, Optional.empty());
    }

    Optional<String> execute(TestingOperations operations) {
      if (subtask != null && subtask.isPresent()) {
        return operations.subtask(board, exchange, subtask.get());
      }
      return operations.invoke(board, exchange, source, target, reviewedFiles,
          goalResults == null ? List.of() : goalResults);
    }
  }

  @Override
  public List<BoardTool> tools(BoardBaseDbo board) {
    return definitions((call, run) -> call.execute(operations).orElse("RUN_CLOSED"));
  }

  static List<BoardTool> definitions(BiFunction<Call, Run, String> execute) {
    final Map<String, String> commit = Map.of("type", "string",
        "pattern", "^[0-9a-f]{40}([0-9a-f]{24})?$");
    return List.of(
        tool("refresh_testing", "Commit reviewed edits and integrate testing. Implement first "
            + "unless reconciling a possible publication. On NO_CHANGES, continue implementing "
            + "or use subtask action no_change for an already satisfied item.",
            Map.of("subtask", Map.of("type", "object", "additionalProperties", false,
                "required", List.of("action", "sequence", "item", "evidence"),
                "properties", Map.of("action", Map.of("type", "string",
                    "enum", List.of("status", "complete", "no_change", "correct", "fail",
                        "inspect")),
                    "sequence", Map.of("type", "integer"), "item", Map.of("type", "integer"),
                    "evidence", Map.of("type", "string")))), execute),
        tool("publish_testing", "Publish the READY source against its exact target. "
            + "Use [] for reviewedFiles except for Micro. When AI tests are enabled, "
            + "include the final goalResults array. Never publish with a failed goal.",
            Map.of("source", commit, "target", commit, "reviewedFiles",
                Map.of("type", "array", "items", Map.of("type", "string")), "goalResults",
                Map.of("type", "array", "items", Map.of("type", "object"))), execute));
  }

  private static BoardTool tool(String name, String help, Map<String, Object> fields,
      BiFunction<Call, Run, String> execute) {
    final List<String> required = fields.keySet().stream()
        .filter(field -> !field.equals("goalResults") && !field.equals("subtask")).toList();
    final Tool tool = Tool.builder(name, Map.<String, Object>of("type", "object",
        "properties", fields, "additionalProperties", false, "required", required))
        .description(help).annotations(ToolAnnotations.builder().readOnlyHint(false)
            .destructiveHint(false).idempotentHint(true).openWorldHint(true).build()).build();
    return new BoardTool(tool, BoardTool.Access.IMPLEMENTATION, (context, request) -> {
      final String result = BoardTool.implementation(context).map(scope -> {
        final Map<String, Object> args = request.arguments() == null
            ? Map.of() : request.arguments();
        if (!fields.keySet().containsAll(args.keySet()) || !args.keySet().containsAll(required)) {
          return "INVALID_INPUT";
        }
        final List<String> reviewed = args.get("reviewedFiles") instanceof List<?> list
            ? list.stream().map(String.class::cast).toList() : List.of();
        return execute.apply(new Call(scope.board(), scope.implementation().orElseThrow(),
            Optional.ofNullable((String) args.get("source")),
            Optional.ofNullable((String) args.get("target")), reviewed,
            args.get("goalResults") instanceof List<?> goals ? goals : List.of(),
            args.get("subtask") instanceof Map<?, ?> values
                ? Optional.of(SubtaskCommand.parse(values)) : Optional.empty()),
            scope.run().orElseThrow());
      }).orElse("NOT_AUTHORIZED");
      return CallToolResult.builder().addTextContent(result).isError(result.startsWith("BLOCKED")
          || result.equals("NOT_AUTHORIZED") || result.equals("INVALID_INPUT")
          || result.equals("RUN_CLOSED") || result.equals("UNAVAILABLE")).build();
    });
  }
}
