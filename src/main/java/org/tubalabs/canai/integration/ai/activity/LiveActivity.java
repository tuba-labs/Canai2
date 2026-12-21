package org.tubalabs.canai.integration.ai.activity;

import java.util.Optional;
import lombok.Builder;
import lombok.NonNull;

/** Only the activity classification enters the timing log. */
@Builder(toBuilder = true)
public record LiveActivity(@NonNull AgentActivity activity, long startedAtMs,
                           @NonNull Optional<String> status, @NonNull Optional<WhipReaction> whip) {
  public LiveActivity(AgentActivity activity, long startedAtMs, Optional<String> status) {
    this(activity, startedAtMs, status, Optional.empty());
  }
}
