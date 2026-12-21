package org.tubalabs.canai.app.usage;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Whole attempt times with only the cost measured in the selected hours. */
public record DreamUsage(long start, long end, boolean failed, BigDecimal usd, long samples,
                         long priced, long knownCache) {
  static Map<UUID, DreamUsage> slice(UsageDbo item, UsageTotals part) {
    if (item.kind() != UsageDbo.Kind.ATTEMPT
        || !PromptType.DREAMING.name().equals(item.dimensions().work())) {
      return Map.of();
    }
    return Map.of(item.id(), new DreamUsage(item.start(), item.end(), item.failed(), part.usd,
        part.samples, part.priced, part.knownCache));
  }

  DreamUsage combine(DreamUsage other) {
    return new DreamUsage(start, end, failed, usd.add(other.usd), samples + other.samples,
        priced + other.priced, knownCache + other.knownCache);
  }
}
