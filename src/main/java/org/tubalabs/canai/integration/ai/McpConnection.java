package org.tubalabs.canai.integration.ai;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Short-lived run credentials. Never serialize into a prompt, command line or event. */
public final class McpConnection implements AutoCloseable {
  public static final String TOKEN_ENV = "CANAI_MCP_TOKEN";
  private final RunCounters counters = new RunCounters();
  private final URI endpoint;
  private final String token;
  private final Optional<Duration> leaseTimeout;
  private final Supplier<List<ResourceWait>> waits;
  private final Runnable revoke;

  public McpConnection(URI endpoint, String token, Runnable revoke) {
    this(endpoint, token, Optional.empty(), revoke);
  }

  public McpConnection(URI endpoint, String token, Optional<Duration> leaseTimeout,
      Runnable revoke) {
    this(endpoint, token, leaseTimeout, List::of, revoke);
  }

  public McpConnection(URI endpoint, String token, Optional<Duration> leaseTimeout,
      Supplier<List<ResourceWait>> waits, Runnable revoke) {
    this.endpoint = Objects.requireNonNull(endpoint);
    this.token = Objects.requireNonNull(token);
    this.leaseTimeout = Objects.requireNonNull(leaseTimeout);
    this.waits = Objects.requireNonNull(waits);
    this.revoke = Objects.requireNonNull(revoke);
  }

  public RunCounters counters() {
    return counters;
  }

  public URI endpoint() {
    return endpoint;
  }

  public String token() {
    return token;
  }

  public Optional<Duration> leaseTimeout() {
    return leaseTimeout;
  }

  public Supplier<List<ResourceWait>> resourceWaits() {
    return waits;
  }

  public record ResourceWait(Instant start, Instant end) {
  }

  @Override
  public void close() {
    revoke.run();
  }
}
