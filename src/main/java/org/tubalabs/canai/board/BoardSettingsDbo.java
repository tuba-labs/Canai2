package org.tubalabs.canai.board;

import java.util.Objects;
import java.util.Optional;
import lombok.Builder;
import org.tubalabs.canai.integration.ai.EngineChoice;

@Builder(toBuilder = true)
public record BoardSettingsDbo(
    Optional<Integer> maxParallelism,
    Optional<EngineChoice> suggestedDesignEngine,
    Optional<EngineChoice> suggestedImplementationEngine,
    Optional<EngineChoice> suggestedMergeEngine,
    Optional<EngineChoice> suggestedWithdrawTicketEngine) {
  public BoardSettingsDbo {
    maxParallelism = Objects.requireNonNullElse(maxParallelism, Optional.empty());
    suggestedDesignEngine = Objects.requireNonNullElse(suggestedDesignEngine, Optional.empty());
    suggestedImplementationEngine =
        Objects.requireNonNullElse(suggestedImplementationEngine, Optional.empty());
    suggestedMergeEngine = Objects.requireNonNullElse(suggestedMergeEngine, Optional.empty());
    suggestedWithdrawTicketEngine =
        Objects.requireNonNullElse(suggestedWithdrawTicketEngine, Optional.empty());
  }
}
