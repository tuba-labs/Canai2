package org.tubalabs.canai.board.investigation;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.integration.ai.ContextUsage;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.preparation.Preparation;

@Builder(toBuilder = true)
public record ExchangeDbo(@NonNull UUID turnId, @NonNull UUID id, int number,
                          @NonNull Instant started, Optional<Instant> completed,
                          @NonNull Status status, Optional<String> branch, Optional<String> commit,
                          Optional<EngineChoice> engine, Optional<UUID> thread,
                          Optional<TokenUsage> usage, Optional<String> error,
                          Optional<ContextUsage> context, Optional<ContextUsage> beforeContext,
                          Optional<Preparation> preparation, Optional<UUID> guidance,
                          Optional<DraftReview> draftReview) {
  public ExchangeDbo {
    draftReview = draftReview == null ? Optional.empty() : draftReview;
    preparation = preparation == null ? Optional.empty() : preparation;
    guidance = guidance == null ? Optional.empty() : guidance;
  }

  public enum Status {
    RUNNING, COMPLETED, FAILED, STOPPED
  }

  public enum DraftReview {
    PENDING, REVIEWED, INCOMPLETE
  }

  static ExchangeDbo begin(UUID turn, int number) {
    return new ExchangeDbo(turn, UUID.randomUUID(), number, Instant.now(), Optional.empty(),
        Status.RUNNING, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
        Optional.empty(), Optional.empty());
  }
}
