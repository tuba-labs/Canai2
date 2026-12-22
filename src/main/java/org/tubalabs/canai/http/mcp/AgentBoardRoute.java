package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.agent.LocalJmx;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.http.mcp.AgentBoardMBean.Observation;
import org.tubalabs.canai.http.mcp.AgentBoardMBean.Request;

/** Board reads wait through the sealed interval. Lease traffic never needs the application. */
@Slf4j
public final class AgentBoardRoute implements BoardToolSet, ToolUsage, AutoCloseable {
  private volatile LocalJmx<AgentBoardMBean> owner;
  private final ManagedTestingCalls testing = new ManagedTestingCalls(
      () -> Optional.ofNullable(owner).map(LocalJmx::api));

  public void bind(long pid) throws IOException {
    bind(LocalJmx.open(pid, AgentBoardMBean.NAME, AgentBoardMBean.class));
  }

  synchronized void bind(LocalJmx<AgentBoardMBean> next) {
    close();
    owner = next;
  }

  @Override
  public synchronized void close() {
    final LocalJmx<AgentBoardMBean> previous = owner;
    owner = null;
    if (previous != null) {
      try {
        previous.close();
      } catch (final IOException disconnected) {
        log.debug("Previous board listener disconnected.");
      }
    }
  }

  @Override
  public List<BoardTool> tools(BoardBaseDbo board) {
    final Stream<BoardTool> reads = Stream.concat(
        Arrays.stream(TicketTool.values()).map(TicketTool::definition),
        Stream.concat(Arrays.stream(KnowledgeTool.values()).map(KnowledgeTool::definition),
            Stream.of(CodebaseTools.DEFINITION)))
        .map(tool -> new BoardTool(tool, BoardTool.Access.AUTHENTICATED, (context, request) -> {
          final Scope scope = BoardMcpController.scope(context).orElseThrow();
          final String input = AgentJson.encode(new Request(board, scope.revision(), tool.name(),
              request.arguments()));
          final String result = await(api -> api.read(input), String::isEmpty, "", scope.expires());
          return result.isEmpty()
              ? CallToolResult.builder().isError(true).addTextContent("UNAVAILABLE").build()
              : AgentJson.decode(result, CallToolResult.class);
        }));
    return Stream.concat(reads, TestingTools.definitions(testing::invoke).stream()).toList();
  }

  @Override
  public void record(String board, String name, Origin origin, Instant invocation,
      boolean success) {
    final String event = AgentJson.encode(new Observation(board, name, invocation, success));
    // Usage delivery cannot hold up a resource grant during handover.
    Thread.startVirtualThread(() ->
        await(api -> api.report(event), pending -> !pending, false, Instant.MAX));
  }

  private <T> T await(Function<AgentBoardMBean, T> call, Predicate<T> pending, T unavailable,
      Instant expiry) {
    final long limit = System.nanoTime() + Duration.ofSeconds(45).toNanos();
    while (System.nanoTime() < limit && Instant.now().isBefore(expiry)) {
      final LocalJmx<AgentBoardMBean> current = owner;
      if (current != null) {
        try {
          final T result = call.apply(current.api());
          if (!pending.test(result)) {
            return result;
          }
        } catch (final RuntimeException disconnected) {
          if (owner == current) {
            return unavailable;
          }
        }
      }
      try {
        Thread.sleep(100);
      } catch (final InterruptedException interrupted) {
        Thread.currentThread().interrupt();
        break;
      }
    }
    return unavailable;
  }
}
