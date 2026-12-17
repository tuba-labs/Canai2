package org.tubalabs.canai.integration.ai.quota;

import java.util.Optional;
import lombok.NonNull;

/** Display details supplied by the harness for an allowance. */
public record QuotaAccount(@NonNull Optional<String> subscription,
                           @NonNull Optional<String> username) {
  public static final QuotaAccount UNKNOWN = new QuotaAccount(Optional.empty(), Optional.empty());
}
