package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.usage.tests.TestTimingSession;
import org.tubalabs.canai.app.usage.tests.TestTimingSession.Batch;
import org.tubalabs.canai.tools.RepositoryFiles;

@Component
record TestTimingTools(CanaiRuntimeDirectory runtime) implements BoardToolSet {
  @Override
  public List<BoardTool> tools(BoardBaseDbo board) {
    final Map<String, Object> entry = Map.of("type", "object", "additionalProperties", false,
        "required", List.of("suite", "test", "outcome", "seconds"), "properties", Map.of(
            "suite", Map.of("type", "string", "maxLength", 384),
            "test", Map.of("type", "string", "maxLength", 128),
            "outcome", Map.of("type", "string", "enum", List.of("passed", "failed")),
            "seconds", Map.of("type", "number", "minimum", 0, "maximum", 86400)));
    final Tool tool = Tool.builder("report_test_timings", Map.<String, Object>of(
        "type", "object", "additionalProperties", false, "required", List.of("action", "run"),
        "properties", Map.of(
            "action", Map.of("type", "string", "enum", List.of("begin", "surefire", "cases")),
            "run", Map.of("type", "integer", "minimum", 1, "maximum", 10000),
            "batch", Map.of("type", "integer", "minimum", 1, "maximum", 1000),
            "more", Map.of("type", "boolean"),
            "cases", Map.of("type", "array", "maxItems", 100, "items", entry))))
        .description("""
            Optional test statistics. Call action="begin" immediately before each test command
            to mark the start of its report window. Start at run=1 and increment per invocation,
            including reruns. Reuse the same run and batch for delivery retries.
            After the command, even on failure, finish the same run with one of these actions:
            - action="surefire" imports fresh Surefire XML from this run only
              (target/surefire-reports/TEST-*.xml). Never transcribe the XML.
            - action="cases" sends measured seconds with qualified suite and method IDs
              without arguments. Send up to 100 cases per batch, starting at batch=1.
              Increment the batch number and set more=true on all but the last batch.
            Include fast passes, measured zero durations and timed failures.
            Omit skipped, reused and untimed tests. Unfinished runs mark statistics as partial.""")
        .annotations(ToolAnnotations.builder().readOnlyHint(false).destructiveHint(false)
            .idempotentHint(true).openWorldHint(false).build()).build();
    return List.of(new BoardTool(tool, BoardTool.Access.TEST_TIMINGS, (context, request) -> {
      final String result = BoardTool.timings(context)
          .map(session -> report(board, session, request.arguments())).orElse("NOT_AUTHORIZED");
      return CallToolResult.builder().addTextContent(result)
          .isError(result.equals("NOT_AUTHORIZED")).build();
    }));
  }

  private String report(BoardBaseDbo board, TestTimingSession session, Map<String, Object> args) {
    try {
      final Path root = runtime.path().resolve("board-usage");
      final Path directory = root.resolve(board.id()).normalize();
      if (!root.equals(directory.getParent())) {
        return "UNAVAILABLE";
      }
      new RepositoryFiles(runtime.path()).createDirectories(directory);
      final Batch batch = args.get("cases") instanceof List<?> cases
          ? new Batch(((Number) args.getOrDefault("batch", 1)).intValue(),
              Boolean.TRUE.equals(args.get("more")), cases) : null;
      return session.report(directory, ((Number) args.get("run")).intValue(),
          (String) args.get("action"), batch);
    } catch (final IOException | RuntimeException unavailable) {
      return "UNAVAILABLE";
    }
  }
}
