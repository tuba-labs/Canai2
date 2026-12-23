package org.tubalabs.canai.http.dashboard;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.tubalabs.canai.app.metrics.history.ResourceHistory;
import org.tubalabs.canai.app.metrics.history.ResourceReport;
import org.tubalabs.canai.app.usage.TokenReport;
import org.tubalabs.canai.app.usage.UsageHistory;

@Controller
@RequiredArgsConstructor
class MetricsController {
  private final ResourceHistory resources;
  private final UsageHistory history;

  @GetMapping("/metrics")
  String page() {
    return "metrics";
  }

  @GetMapping("/metrics/snapshot")
  ResponseEntity<Snapshot> snapshot(@RequestParam Map<String, String> params) {
    final DashboardPeriod period = DashboardPeriod.parse(params);
    final long from = period.from();
    final long to = period.to();
    final Snapshot snapshot = new Snapshot(from, to, period.at(),
        resources.report(from, to, period.at()), history.tokens(from, to));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(snapshot);
  }

  record Snapshot(long from, long to, long at, ResourceReport resources, TokenReport tokens) {
  }
}
