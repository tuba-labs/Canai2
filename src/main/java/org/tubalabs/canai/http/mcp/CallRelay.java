package org.tubalabs.canai.http.mcp;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.ai.McpEndpoint;

/** A stable loopback endpoint for one call. Only the owning app supplies the upstream grant. */
public final class CallRelay implements AutoCloseable {
  private static final HttpClient HTTP = HttpClient.newBuilder()
      .version(HttpClient.Version.HTTP_1_1).proxy(HttpClient.Builder.NO_PROXY).build();
  private final HttpServer server;
  private final String path;
  private final String token = UUID.randomUUID().toString();
  private McpConnection target;
  private boolean closed;

  public CallRelay(McpConnection connection) throws IOException {
    path = connection.endpoint().getRawPath();
    bind(connection);
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(path, this::forward);
    server.setExecutor(Thread::startVirtualThread);
    server.start();
  }

  public McpConnection connection() {
    final URI address = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path);
    return new McpConnection(address, token, this::close);
  }

  public synchronized void bind(McpConnection connection) {
    final URI endpoint = connection.endpoint();
    if (!"http".equals(endpoint.getScheme()) || !"127.0.0.1".equals(endpoint.getHost())
        || endpoint.getRawUserInfo() != null || endpoint.getRawQuery() != null
        || endpoint.getRawFragment() != null || !McpEndpoint.isBoardPath(path)
        || !path.equals(endpoint.getRawPath()) || endpoint.getPort() <= 0) {
      throw new IllegalArgumentException("Invalid local MCP endpoint.");
    }
    if (!closed) {
      target = connection;
      notifyAll();
    }
  }

  public synchronized void detach() {
    target = null;
  }

  private synchronized McpConnection awaitTarget() throws InterruptedException {
    final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
    while (target == null && !closed) {
      final long left = end - System.nanoTime();
      if (left <= 0) {
        break;
      }
      TimeUnit.NANOSECONDS.timedWait(this, left);
    }
    return target;
  }

  private void forward(HttpExchange exchange) throws IOException {
    try (exchange) {
      final String host = "127.0.0.1:" + server.getAddress().getPort();
      final String origin = exchange.getRequestHeaders().getFirst("Origin");
      exchange.getResponseHeaders().set("Cache-Control", "no-store");
      if (!"POST".equals(exchange.getRequestMethod())
          || !host.equals(exchange.getRequestHeaders().getFirst("Host"))
          || origin != null && !origin.equals("http://" + host)
          || exchange.getRequestHeaders().keySet().stream().anyMatch(header ->
              header.equalsIgnoreCase("Forwarded")
                  || header.toLowerCase(Locale.ROOT).startsWith("x-forwarded-"))
          || !path.equals(exchange.getRequestURI().toString())
          || !("Bearer " + token).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
        exchange.sendResponseHeaders(401, -1);
        return;
      }
      final byte[] body = exchange.getRequestBody().readNBytes(65537);
      if (body.length > 65536) {
        exchange.sendResponseHeaders(413, -1);
        return;
      }
      try {
        final McpConnection owner = awaitTarget();
        if (owner == null) {
          exchange.sendResponseHeaders(503, -1);
          return;
        }
        final HttpRequest.Builder request = HttpRequest.newBuilder(owner.endpoint())
            .header("Authorization", "Bearer " + owner.token()).timeout(Duration.ofMinutes(2))
            .POST(HttpRequest.BodyPublishers.ofByteArray(body));
        for (final String header : List.of("Accept", "Content-Type", "MCP-Protocol-Version")) {
          final String value = exchange.getRequestHeaders().getFirst(header);
          if (value != null) {
            request.header(header, value);
          }
        }
        final HttpResponse<byte[]> response = HTTP.send(request.build(),
            HttpResponse.BodyHandlers.ofByteArray());
        response.headers().firstValue("Content-Type")
            .ifPresent(value -> exchange.getResponseHeaders().set("Content-Type", value));
        exchange.sendResponseHeaders(response.statusCode(),
            response.body().length == 0 ? -1 : response.body().length);
        exchange.getResponseBody().write(response.body());
      } catch (final InterruptedException interrupted) {
        Thread.currentThread().interrupt();
        exchange.sendResponseHeaders(503, -1);
      }
    }
  }

  @Override
  public void close() {
    synchronized (this) {
      if (closed) {
        return;
      }
      closed = true;
      target = null;
      notifyAll();
    }
    server.stop(0);
  }
}
