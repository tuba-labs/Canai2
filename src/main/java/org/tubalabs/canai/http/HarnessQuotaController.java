package org.tubalabs.canai.http;

import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.quota.HarnessQuota;
import org.tubalabs.canai.integration.ai.quota.HarnessQuotaCache;

@RestController
@RequiredArgsConstructor
class HarnessQuotaController {
  private final HarnessRegistry harnesses;
  private final HarnessQuotaCache quotas;

  @GetMapping(path = "/harnesses/{id}/quota", params = "details=true")
  ResponseEntity<QuotaDisplay> display(@PathVariable String id) {
    final Harness harness = installed(id);
    final List<HarnessQuota> balances = quotas.remaining(harness);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(QuotaDisplay.forHeader(harness.name(), balances, Instant.now()));
  }

  @GetMapping(path = "/harnesses/{id}/quota", params = "details!=true",
      produces = "text/plain;charset=UTF-8")
  ResponseEntity<String> remaining(@PathVariable String id) {
    final List<HarnessQuota> balances = quotas.remaining(installed(id));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(QuotaDisplay.summary(balances));
  }

  private Harness installed(String id) {
    return harnesses.find(id).filter(Harness::enabled)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }
}
