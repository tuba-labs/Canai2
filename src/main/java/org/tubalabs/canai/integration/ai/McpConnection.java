package org.tubalabs.canai.integration.ai;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/** Short-lived run credentials. Never serialize into a prompt, command line or event. */
public final class McpConnection implements AutoCloseable {
  public static final String TOKEN_ENV = "CANAI_MCP_TOKEN";
  private final URI endpoint;
  private final String token;
  private final Optional<Duration> leaseTimeout;
  private final Runnable revoke;

  public McpConnection(URI endpoint, String token, Runnable revoke) {
    this(endpoint, token, Optional.empty(), revoke);
  }

  public McpConnection(URI endpoint, String token, Optional<Duration> leaseTimeout,
      Runnable revoke) {
    this.endpoint = Objects.requireNonNull(endpoint);
    this.token = Objects.requireNonNull(token);
    this.leaseTimeout = Objects.requireNonNull(leaseTimeout);
    this.revoke = Objects.requireNonNull(revoke);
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

  @Override
  public void close() {
    revoke.run();
  }
}
