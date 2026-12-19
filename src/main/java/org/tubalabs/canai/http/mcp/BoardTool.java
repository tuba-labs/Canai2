package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpServer.StatelessSyncSpecification;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import java.util.Optional;
import java.util.function.BiFunction;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;

record BoardTool(Tool definition, Access access,
                 BiFunction<McpTransportContext, CallToolRequest, CallToolResult> handler) {
  enum Access {
    AUTHENTICATED, ELIGIBLE_MANAGED_RUN
  }

  void register(StatelessSyncSpecification server) {
    if (access == Access.ELIGIBLE_MANAGED_RUN) {
      server.addToolFilter((context, tool) ->
          !definition.name().equals(tool.name()) || run(context).isPresent());
    }
    server.toolCall(definition, handler);
  }

  static BoardTool forLeaseRun(Tool definition,
      BiFunction<Run, CallToolRequest, CallToolResult> handler) {
    return new BoardTool(definition, Access.ELIGIBLE_MANAGED_RUN, (context, request) ->
        run(context).map(owner -> handler.apply(owner, request)).orElseGet(() ->
            CallToolResult.builder().isError(true).addTextContent("NOT_AUTHORIZED").build()));
  }

  private static Optional<Run> run(McpTransportContext context) {
    return BoardMcpController.scope(context).flatMap(Scope::run).filter(Run::available);
  }
}
