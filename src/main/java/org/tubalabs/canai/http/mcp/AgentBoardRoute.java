package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.http.mcp.AgentBoardMBean.Observation;
import org.tubalabs.canai.http.mcp.AgentBoardMBean.Request;

/** Board reads wait through the sealed interval. Lease traffic never needs the application. */
@Slf4j
public final class AgentBoardRoute implements BoardToolSet, ToolUsage, AutoCloseable {
  private static final Duration SHORT_WAIT = Duration.ofSeconds(45);

  private volatile BoardCallbackLink owner;
  private final ManagedTestingCalls testing = new ManagedTestingCalls(
      () -> Optional.ofNullable(owner).flatMap(BoardCallbackLink::connection)
          .filter(BoardCallback::readyForTesting));

  public void bind(long pid) throws IOException {
    bind(BoardCallbackLink.attach(pid));
  }

  @Override
  public void close() {
    bind(null);
  }

  synchronized void bind(BoardCallbackLink next) {
    final BoardCallbackLink previous = owner;
    owner = next;
    if (previous != null) {
      previous.close();
    }
  }

  @Override
  public List<BoardTool> tools(BoardBaseDbo board) {
    final Stream<BoardTool> reads = Stream.concat(
        Arrays.stream(TicketTool.values()).map(TicketTool::definition),
        Stream.concat(Arrays.stream(KnowledgeTool.values()).map(KnowledgeTool::definition),
            Stream.of(CodebaseTools.DEFINITION, BoardStatusTools.STATUS, BoardStatusTools.PROBLEMS)))
        .map(tool -> new BoardTool(tool, BoardTool.Access.AUTHENTICATED, (context, request) -> {
          final Scope scope = BoardMcpController.scope(context).orElseThrow();
          final String input = AgentJson.encode(new Request(board, scope.revision(), tool.name(),
              request.arguments()));
          final String result = await(api -> api.read(input), String::isEmpty, "",
              () -> Instant.now().isBefore(scope.expires())
                  && scope.run().map(Run::available).orElse(true),
              scope.run().isPresent() ? ManagedTestingCalls.HANDOVER : SHORT_WAIT);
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
        await(api -> api.report(event), pending -> !pending, false, () -> true, SHORT_WAIT));
  }

  private <T> T await(Function<AgentBoardMBean, T> call, Predicate<T> pending, T unavailable,
      BooleanSupplier available, Duration timeout) {
    final long start = System.nanoTime();
    while (!Thread.currentThread().isInterrupted() && System.nanoTime() - start < timeout.toNanos()
        && available.getAsBoolean()) {
      final BoardCallbackLink current = owner;
      final Optional<BoardCallback> board =
          Optional.ofNullable(current).flatMap(BoardCallbackLink::connection);
      if (board.isPresent()) {
        try {
          final T result = call.apply(board.orElseThrow());
          if (!pending.test(result)) {
            return result;
          }
        } catch (final RuntimeException failure) {
          // BoardCallback handles lost connections. Application errors are terminal.
          log.warn("Board callback failed during MCP dispatch.", failure);
          return unavailable;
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
