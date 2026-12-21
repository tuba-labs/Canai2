package org.tubalabs.canai.http;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.tubalabs.canai.app.metrics.MetricsService;

@Controller
@RequiredArgsConstructor
class MetricsController {
  private final MetricsService metrics;

  @GetMapping("/metrics")
  String page() {
    return "metrics";
  }

  @GetMapping("/metrics/samples")
  ResponseEntity<MetricsService.Snapshot> samples(@RequestParam(defaultValue = "-1") long after) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(metrics.snapshot(after));
  }
}
