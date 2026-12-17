package org.tubalabs.canai.integration.ai.quota;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import lombok.NonNull;

/** A harness's remaining allowance. An empty window denotes an overall balance. */
public sealed interface HarnessQuota {
  String window();

  record Percent(@NonNull String window, @NonNull BigDecimal remaining,
                 @NonNull Optional<Instant> resetsAt, @NonNull QuotaAccount account)
      implements HarnessQuota {
    public Percent(String window, BigDecimal remaining) {
      this(window, remaining, Optional.empty(), QuotaAccount.UNKNOWN);
    }

    public Percent {
      if (remaining.signum() < 0 || remaining.compareTo(BigDecimal.valueOf(100)) > 0) {
        throw new IllegalArgumentException("Quota percentage must be between 0 and 100.");
      }
    }
  }

  record Tokens(@NonNull String window, long remaining) implements HarnessQuota {
    public Tokens {
      if (remaining < 0) {
        throw new IllegalArgumentException("Remaining tokens must be nonnegative.");
      }
    }
  }
}
