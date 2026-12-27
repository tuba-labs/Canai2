package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.ListToolsResult;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;
import org.tubalabs.canai.http.mcp.AgentBoardMBean.Discovery;
import org.tubalabs.canai.http.mcp.AgentBoardMBean.Execution;
import org.tubalabs.canai.http.mcp.AgentBoardMBean.Observation;
import org.tubalabs.canai.http.mcp.AgentBoardMBean.Request;

/** Board reads wait through the sealed interval. Lease traffic never needs the application. */
@Slf4j
public final class AgentBoardRoute implements ToolUsage, AutoCloseable {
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

  public String interact(String input) {
    final String result = current(api -> api.interact(input), () -> true);
    if (result.isEmpty()) {
      throw new IllegalStateException("No application available for provider interaction.");
    }
    return result;
  }

  private String current(Function<BoardCallback, String> operation, BooleanSupplier available) {
    return await(api -> {
      final String reply = operation.apply(api);
      return api.link() == owner && api.link().active(api.board()) ? reply : "";
    }, String::isEmpty, "", available, SHORT_WAIT);
  }

  Optional<ListToolsResult> tools(Scope scope) {
    final String input = AgentJson.encode(new Discovery(scope.board(),
        scope.implementation().isPresent() && scope.run().filter(Run::available).isPresent()));
    final String result = current(api -> api.tools(input), () -> active(scope));
    return result.startsWith("{") && active(scope)
        ? Optional.of(AgentJson.decode(result, ListToolsResult.class)) : Optional.empty();
  }

  CallToolResult call(Scope scope, CallToolRequest call) {
    final Request request = new Request(scope.board(), scope.revision(), call.name(),
        call.arguments(), call.meta());
    final String input = AgentJson.encode(request);
    final Instant start = Instant.now();
    // The board alone classifies the tool. Read dispatch never starts a write.
    String result = await(api -> api.read(input), String::isEmpty, "",
        () -> active(scope), scope.run().isPresent() ? ManagedTestingCalls.HANDOVER : SHORT_WAIT);
    if (AgentBoardMBean.IMPLEMENTATION.equals(result)) {
      if (scope.implementation().isEmpty() || scope.run().isEmpty()) {
        return error("NOT_AUTHORIZED");
      }
      final Execution write = new Execution(request, scope.implementation().orElseThrow());
      result = testing.invoke(write, scope.run().orElseThrow());
    }
    if ("NOT_AUTHORIZED".equals(result)) {
      return error(result);
    }
    final CallToolResult reply = result.startsWith("{")
        ? AgentJson.decode(result, CallToolResult.class)
        : error("RUN_CLOSED".equals(result) ? result : "UNAVAILABLE");
    final boolean success = !Boolean.TRUE.equals(reply.isError());
    scope.counters().ifPresent(counters -> counters.internal(call.name(), success));
    record(scope.board().id(), call.name(), scope.origin(), start, success);
    return reply;
  }

  private static boolean active(Scope scope) {
    return Instant.now().isBefore(scope.expires()) && scope.run().map(Run::available).orElse(true);
  }

  private static CallToolResult error(String message) {
    return CallToolResult.builder().isError(true).addTextContent(message).build();
  }

  @Override
  public void record(String board, String name, Origin origin, Instant invocation,
      boolean success) {
    final String event = AgentJson.encode(new Observation(board, name, invocation, success));
    // Usage delivery cannot hold up a resource grant during handover.
    Thread.startVirtualThread(() ->
        await(api -> api.report(event), pending -> !pending, false, () -> true, SHORT_WAIT));
  }

  private <T> T await(Function<BoardCallback, T> call, Predicate<T> pending, T unavailable,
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
