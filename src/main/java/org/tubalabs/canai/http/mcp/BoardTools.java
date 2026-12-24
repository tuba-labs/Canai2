package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServer.StatelessSyncSpecification;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.spec.McpSchema.ServerCapabilities;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpStatelessServerTransport;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.mcp.McpToolUsage;
import org.tubalabs.canai.app.mcp.McpUsage;

@Component
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class BoardTools {
  private final List<BoardToolSet> sets;
  private final McpUsage usage;

  McpStatelessSyncServer server(McpStatelessServerTransport transport, BoardBaseDbo board) {
    return server(transport, tools(board).toList(), usage::record);
  }

  static McpStatelessSyncServer server(McpStatelessServerTransport transport,
      List<BoardTool> registered, ToolUsage usage) {
    final Set<String> names = registered.stream().map(tool -> tool.definition().name())
        .collect(Collectors.toUnmodifiableSet());
    // Keep long waits off the SDK's shared pool so acquisitions cannot starve a release.
    final StatelessSyncSpecification server = McpServer.sync(
        new UsageTransport(transport, names, usage)).immediateExecution(true)
        .capabilities(ServerCapabilities.builder().tools(false).build());
    registered.forEach(tool -> tool.register(server));
    return server.build();
  }

  public Catalog catalog(BoardBaseDbo board) {
    final List<Entry> entries = tools(board)
        .filter(tool -> tool.access() != BoardTool.Access.IMPLEMENTATION).map(tool -> {
          final Tool definition = tool.definition();
          return new Entry(definition.name(), definition.description(), definition.inputSchema(),
              tool.access() != BoardTool.Access.AUTHENTICATED,
              tool.access() == BoardTool.Access.IMPLEMENTATION,
              tool.access() == BoardTool.Access.CREATION,
              tool.access() == BoardTool.Access.PROPOSAL,
              usage.read(board.id(), definition.name()));
        }).sorted(Comparator.comparing(Entry::name)).toList();
    final List<McpToolUsage> counts = entries.stream()
        .flatMap(entry -> entry.usage().stream()).toList();
    final boolean complete = counts.size() == entries.size();
    return new Catalog(usage.trackingStarted(), entries.size(),
        complete ? counts.stream().filter(stat -> stat.calls() > 0).count() : null,
        complete ? counts.stream().mapToLong(McpToolUsage::calls).sum() : null, entries);
  }

  Stream<BoardTool> tools(BoardBaseDbo board) {
    return sets.stream().flatMap(set -> set.tools(board).stream());
  }

  public record Catalog(Optional<Instant> trackingStarted, int totalTools, Long usedTools,
                        Long totalCalls, List<Entry> tools) {
  }

  public record Entry(String name, String description, Map<String, Object> inputSchema,
                      boolean eligibleManagedOnly, boolean implementationOnly, boolean creationOnly,
                      boolean proposalOnly, Optional<McpToolUsage> usage) {
  }
}
