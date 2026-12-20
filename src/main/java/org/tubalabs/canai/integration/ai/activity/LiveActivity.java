package org.tubalabs.canai.integration.ai.activity;

import java.util.Optional;
import lombok.NonNull;

/** Status text is transient. Only the activity classification enters the timing log. */
public record LiveActivity(@NonNull AgentActivity activity, long startedAtMs,
                           @NonNull Optional<String> status) {
}
