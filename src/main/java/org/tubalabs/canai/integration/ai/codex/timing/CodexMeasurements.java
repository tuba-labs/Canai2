package org.tubalabs.canai.integration.ai.codex.timing;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;

/** Only duration fields leave the local OTLP receiver. Never persist payloads or attributes. */
@RequiredArgsConstructor
final class CodexMeasurements {
  private static final String INFERENCE = "codex.responses_api_inference_time.duration_ms";
  private final CodexTiming timing;

  void read(JsonNode packet) {
    for (final JsonNode resource : packet.path("resourceSpans")) {
      for (final JsonNode scope : resource.path("scopeSpans")) {
        for (final JsonNode span : scope.path("spans")) {
          if ("codex.sampling".equals(span.path("name").textValue())) {
            sampling(span);
          }
        }
      }
    }
    for (final JsonNode resource : packet.path("resourceMetrics")) {
      for (final JsonNode scope : resource.path("scopeMetrics")) {
        for (final JsonNode metric : scope.path("metrics")) {
          if (INFERENCE.equals(metric.path("name").textValue())) {
            inference(metric.path("histogram"));
          }
        }
      }
    }
  }

  private void sampling(JsonNode span) {
    final long start = span.path("startTimeUnixNano").asLong(-1);
    final long end = span.path("endTimeUnixNano").asLong(-1);
    if (start > 0 && end > start) {
      timing.sample(TimeUnit.NANOSECONDS.toMillis(start), TimeUnit.NANOSECONDS.toMillis(end));
    }
  }

  private void inference(JsonNode histogram) {
    final int temporality = histogram.path("aggregationTemporality").asInt();
    if (temporality != 1 && temporality != 2) {
      return;
    }
    double sum = 0;
    boolean present = false;
    for (final JsonNode point : histogram.path("dataPoints")) {
      final JsonNode value = point.path("sum");
      if (value.isNumber() && value.doubleValue() >= 0) {
        sum += value.doubleValue();
        present = true;
      }
    }
    if (present && Double.isFinite(sum)) {
      timing.inference(Math.round(sum), temporality == 1);
    }
  }
}
