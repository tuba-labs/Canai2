package org.tubalabs.canai.http;

import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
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

  @GetMapping(path = "/harnesses/{id}/quota", produces = "text/plain;charset=UTF-8")
  ResponseEntity<String> remaining(@PathVariable String id) {
    final Harness harness = harnesses.find(id).filter(Harness::enabled)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    final List<HarnessQuota> balances = quotas.remaining(harness);
    final String label = balances.isEmpty() ? "Quota unavailable"
        : balances.stream().map(HarnessQuotaController::label).collect(Collectors.joining(" · "));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(label);
  }

  private static String label(HarnessQuota quota) {
    final String amount = switch (quota) {
      case HarnessQuota.Percent percent -> percent.remaining().stripTrailingZeros().toPlainString()
          + "% left";
      case HarnessQuota.Tokens tokens -> NumberFormat.getIntegerInstance(Locale.ENGLISH)
          .format(tokens.remaining()) + (tokens.remaining() == 1 ? " token left" : " tokens left");
    };
    return quota.window().isEmpty() ? amount : quota.window() + " " + amount;
  }
}
