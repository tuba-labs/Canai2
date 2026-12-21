package org.tubalabs.canai.integration.ai.codex.timing;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.ai.RunTiming;

class CodexTelemetryTest {
  private final ObjectMapper json = new ObjectMapper();

  @Test
  void acceptsOnlyLocalRunPacketsAndIgnoresRetrySpansAndNetworkMetrics() throws Exception {
    final CodexTiming timing = new CodexTiming();
    final CodexTiming second = new CodexTiming();
    try (final CodexTelemetry first = CodexTelemetry.open(json, timing).orElseThrow();
        final CodexTelemetry other = CodexTelemetry.open(json, second).orElseThrow();
        final HttpClient client = HttpClient.newHttpClient()) {
      final List<String> options = first.options();
      assertThat(options).hasSize(4);
      assertThat(options.get(1)).startsWith("otel.trace_exporter=").contains("protocol='json'");
      assertThat(options.get(3)).startsWith("otel.metrics_exporter=");
      assertThat(options).isNotEqualTo(other.options());
      final URI traces = URI.create(options.get(1).split("'")[1]);
      final URI metrics = URI.create(options.get(3).split("'")[1]);
      assertThat(traces.getHost()).isEqualTo("127.0.0.1");
      final long start = System.currentTimeMillis() * 1000000;
      final String packet = """
          {"resourceSpans":[{"scopeSpans":[{"spans":[
            {"name":"codex.sampling","startTimeUnixNano":"%d","endTimeUnixNano":"%d"},
            {"name":"codex.sampling","startTimeUnixNano":"oops","endTimeUnixNano":"%d"},
            {"name":"codex.tool_blocking","startTimeUnixNano":"%d","endTimeUnixNano":"%d"}
          ]}]}]}
          """.formatted(start, start + 380000000, start, start, start + 900000000);
      assertThat(send(client, traces.resolve("/foreign/traces"), packet)).isEqualTo(404);
      assertThat(send(client, traces, "invalid")).isEqualTo(200);
      assertThat(timing.snapshot(10000).modelMs()).isEmpty();
      assertThat(send(client, traces, packet)).isEqualTo(200);
      assertThat(send(client, traces, packet)).isEqualTo(200);
      assertThat(send(client, metrics, metrics(1, 120))).isEqualTo(200);
      assertThat(send(client, metrics, metrics(1, 100))).isEqualTo(200);
      final RunTiming result = timing.snapshot(10000);
      assertThat(timing.firstModelRequest()).contains(Instant.ofEpochMilli(start / 1000000));
      assertThat(second.firstModelRequest()).isEmpty();
      assertThat(result.modelMs()).hasValue(380);
      assertThat(result.inferenceMs()).hasValue(220);
      assertThat(result.otherMs()).isEqualTo(9620);
      assertThat(second.snapshot(10000).modelMs()).isEmpty();
    }
  }

  @Test
  void cumulativeInferenceReplacesEarlierTotalsAndDoesNotInventResponseTime() throws IOException {
    final CodexTiming timing = new CodexTiming();
    final CodexMeasurements measurements = new CodexMeasurements(timing);
    measurements.read(json.readTree(metrics(2, 110)));
    measurements.read(json.readTree(metrics(2, 141)));
    final RunTiming result = timing.snapshot(1000);
    assertThat(result.modelMs()).isEmpty();
    assertThat(result.inferenceMs()).hasValue(141);
    assertThat(result.otherMs()).isEqualTo(1000);
  }

  private static String metrics(int temporality, int time) {
    return """
        {"resourceMetrics":[{"scopeMetrics":[{"metrics":[
          {"name":"codex.api_request.duration_ms","histogram":{
            "aggregationTemporality":1,"dataPoints":[{"sum":3000}]}},
          {"name":"codex.responses_api_inference_time.duration_ms","histogram":{
            "aggregationTemporality":%d,"dataPoints":[{"sum":%d}]}}
        ]}]}]}
        """.formatted(temporality, time);
  }

  private static int send(HttpClient client, URI endpoint, String data)
      throws IOException, InterruptedException {
    final HttpRequest request = HttpRequest.newBuilder(endpoint)
        .timeout(Duration.ofSeconds(3)).POST(BodyPublishers.ofString(data)).build();
    return client.send(request, BodyHandlers.discarding()).statusCode();
  }
}
