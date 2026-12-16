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
    Optional<EngineChoice> suggestedWithdrawTicketEngine,
    Optional<String> testingBranch,
    Optional<String> deploymentBranch,
    Optional<RunningPlacement> runningPlacement,
    Optional<Integer> recoveryTimeoutSeconds,
    Optional<Integer> hookTimeoutSeconds) {
  public BoardSettingsDbo {
    maxParallelism = Objects.requireNonNullElse(maxParallelism, Optional.empty());
    suggestedDesignEngine = Objects.requireNonNullElse(suggestedDesignEngine, Optional.empty());
    suggestedImplementationEngine =
        Objects.requireNonNullElse(suggestedImplementationEngine, Optional.empty());
    suggestedMergeEngine = Objects.requireNonNullElse(suggestedMergeEngine, Optional.empty());
    suggestedWithdrawTicketEngine =
        Objects.requireNonNullElse(suggestedWithdrawTicketEngine, Optional.empty());
    testingBranch = Objects.requireNonNullElse(testingBranch, Optional.empty());
    deploymentBranch = Objects.requireNonNullElse(deploymentBranch, Optional.empty());
    runningPlacement = Objects.requireNonNullElse(runningPlacement, Optional.empty());
    recoveryTimeoutSeconds = Objects.requireNonNullElse(recoveryTimeoutSeconds, Optional.empty());
    hookTimeoutSeconds = Objects.requireNonNullElse(hookTimeoutSeconds, Optional.empty());
  }

  public BoardBranches branches() {
    return new BoardBranches(testingBranch, deploymentBranch);
  }
}
