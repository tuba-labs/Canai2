package org.tubalabs.canai.integration.ai.codex.timing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** An invocation-private OTLP/HTTP endpoint. A bind failure leaves command timing available. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class CodexTelemetry implements AutoCloseable {
  private static final int MAX_PACKET = 8 * 1024 * 1024;
  private static final byte[] OK = "{}".getBytes(StandardCharsets.UTF_8);
  private final HttpServer server;
  private final ObjectMapper json;
  private final CodexMeasurements measurements;
  private final String path = "/" + UUID.randomUUID();

  public static Optional<CodexTelemetry> open(ObjectMapper json, CodexTiming timing) {
    try {
      final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      final CodexTelemetry telemetry = new CodexTelemetry(server, json,
          new CodexMeasurements(timing));
      server.createContext(telemetry.path, telemetry::receive);
      server.start();
      return Optional.of(telemetry);
    } catch (final IOException | SecurityException unavailable) {
      return Optional.empty();
    }
  }

  public List<String> options() {
    final String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + path;
    return List.of("-c", exporter("trace", endpoint + "/traces"),
        "-c", exporter("metrics", endpoint + "/metrics"));
  }

  private static String exporter(String signal, String endpoint) {
    return "otel." + signal + "_exporter={otlp-http={endpoint='" + endpoint
        + "',protocol='json'}}";
  }

  private void receive(HttpExchange request) throws IOException {
    try (request) {
      final String target = request.getRequestURI().getPath();
      if (!"POST".equals(request.getRequestMethod())
          || !(target.equals(path + "/traces") || target.equals(path + "/metrics"))) {
        request.sendResponseHeaders(404, -1);
        return;
      }
      final byte[] bytes = request.getRequestBody().readNBytes(MAX_PACKET + 1);
      if (bytes.length <= MAX_PACKET) {
        try {
          measurements.read(json.readTree(bytes));
        } catch (final IOException ignored) {
          // Unsupported telemetry must not block this run or trigger retries.
        }
      }
      request.getResponseHeaders().set("Content-Type", "application/json");
      request.sendResponseHeaders(200, OK.length);
      request.getResponseBody().write(OK);
    }
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
