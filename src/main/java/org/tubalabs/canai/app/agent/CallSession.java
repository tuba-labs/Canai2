package org.tubalabs.canai.app.agent;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.Optional;
import java.util.function.UnaryOperator;
import org.tubalabs.canai.http.mcp.CallRelay;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.McpConnection;

/** In-memory state for an invocation with a live caller, including private sessions. */
final class CallSession {
  final String continuation;
  final SteeringChannel steering = new SteeringChannel(message -> {});
  final CallEvents events;
  final Optional<CallRelay> relay;
  final Optional<McpConnection> connection;
  RunSnapshot result;
  boolean detached;

  CallSession(CallRequest input, String endpoint, String token, UnaryOperator<String> interact) {
    continuation = input.continuation();
    events = new CallEvents(input.mediaBytes(), steering, input.interactiveMcp(),
        input.interaction(), interact);
    final Optional<McpConnection> upstream = endpoint.isEmpty() ? Optional.empty()
        : Optional.of(new McpConnection(URI.create(endpoint), token, () -> {}));
    try {
      relay = continuation.isEmpty() || upstream.isEmpty() ? Optional.empty()
          : Optional.of(new CallRelay(upstream.orElseThrow()));
    } catch (final IOException failure) {
      throw new UncheckedIOException(failure);
    }
    connection = relay.map(CallRelay::connection).or(() -> upstream);
  }

  HarnessRequest invocation(CallRequest input) {
    final RunSubmission run = input.run();
    return new HarnessRequest(run.engine(), run.prompt(), java.nio.file.Path.of(run.workspace()),
        java.nio.file.Path.of(run.directory()), run.access(), events::progress, input.thread(),
        run.steering() ? Optional.of(events) : Optional.empty(), Optional.empty(), run.operation())
        .toBuilder().repositoryFork(run.repositoryFork()).leaveWorkOpen(run.leaveWorkOpen())
        .conversation(input.conversation())
        .media(input.mediaBytes() > 0 ? Optional.of(events) : Optional.empty()).build();
  }

  void detach() {
    if (continuation.isEmpty()) {
      throw new IllegalStateException("This call has no continuation.");
    }
    relay.ifPresent(CallRelay::detach);
    detached = true;
  }

  void resume(String endpoint, String token) {
    if (!detached || relay.isPresent() == endpoint.isEmpty()) {
      throw new IllegalStateException("Cannot resume this call.");
    }
    relay.ifPresent(value -> value.bind(new McpConnection(URI.create(endpoint), token, () -> {})));
    detached = false;
  }
}
