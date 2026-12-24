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
import org.tubalabs.canai.app.usage.tests.TestTimingSession;

record BoardTool(Tool definition, Access access,
                 BiFunction<McpTransportContext, CallToolRequest, CallToolResult> handler) {
  enum Access {
    AUTHENTICATED, ELIGIBLE_MANAGED_RUN, IMPLEMENTATION, TEST_TIMINGS, CREATION, PROPOSAL
  }

  void register(StatelessSyncSpecification server) {
    if (access == Access.ELIGIBLE_MANAGED_RUN) {
      server.addToolFilter((context, tool) ->
          !definition.name().equals(tool.name()) || run(context).isPresent());
    }
    if (access == Access.IMPLEMENTATION) {
      server.addToolFilter((context, tool) ->
          !definition.name().equals(tool.name()) || implementation(context).isPresent());
    }
    if (access == Access.TEST_TIMINGS) {
      server.addToolFilter((context, tool) ->
          !definition.name().equals(tool.name()) || timings(context).isPresent());
    }
    if (access == Access.PROPOSAL) {
      server.addToolFilter((context, tool) -> !definition.name().equals(tool.name())
          || ProposalTools.session(context, tool.name()).isPresent());
    }
    if (access == Access.CREATION) {
      server.addToolFilter((context, tool) -> !definition.name().equals(tool.name())
          || CreationTools.session(context, tool.name()).isPresent());
    }
    server.toolCall(definition, handler);
  }

  static Optional<Scope> implementation(McpTransportContext context) {
    return BoardMcpController.scope(context)
        .filter(scope -> scope.implementation().isPresent()
            && (context instanceof ManagedToolContext || run(context).isPresent()));
  }

  static Optional<TestTimingSession> timings(McpTransportContext context) {
    return BoardMcpController.scope(context).filter(scope -> run(context).isPresent())
        .flatMap(Scope::timings);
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
