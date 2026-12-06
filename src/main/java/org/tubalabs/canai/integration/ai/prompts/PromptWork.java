package org.tubalabs.canai.integration.ai.prompts;

import java.util.List;
import java.util.Optional;
import lombok.Builder;

/** Current work supplied when starting or resuming a workflow step. */
@Builder(toBuilder = true)
public record PromptWork(Optional<String> progress, Optional<String> sourceRef,
                         Optional<String> targetRef, List<String> mergedCommits,
                         List<String> conflicts, Optional<String> reason,
                         Optional<String> boardCheckout) {
  public PromptWork {
    progress = progress == null ? Optional.empty() : progress;
    sourceRef = sourceRef == null ? Optional.empty() : sourceRef;
    targetRef = targetRef == null ? Optional.empty() : targetRef;
    mergedCommits = mergedCommits == null ? List.of() : List.copyOf(mergedCommits);
    conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
    reason = reason == null ? Optional.empty() : reason;
    boardCheckout = boardCheckout == null ? Optional.empty() : boardCheckout;
  }

  public static PromptWork empty() {
    return builder().build();
  }
}
