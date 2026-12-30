package org.tubalabs.canai.board;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Objects;
import java.util.Optional;
import lombok.Builder;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;

@JsonIgnoreProperties({"restartBehaviour", "deploymentBranch"})
@Builder(toBuilder = true)
public record BoardSettingsDbo(
    @JsonAlias("maxParallelism") Optional<Integer> writeParallelism,
    Optional<Integer> readOnlyParallelism,
    Optional<Integer> maxResourceLeases,
    Optional<Integer> maxFactCharacters,
    Optional<EngineChoice> suggestedClassificationEngine,
    Optional<EngineChoice> suggestedDesignEngine,
    Optional<EngineChoice> suggestedImplementationEngine,
    Optional<EngineChoice> suggestedInvestigationEngine,
    Optional<EngineChoice> suggestedInvestigationInterviewEngine,
    Optional<EngineChoice> suggestedMergeEngine,
    Optional<EngineChoice> suggestedWithdrawTicketEngine,
    Optional<String> testingBranch,
    Optional<Integer> workspacePoolSize,
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) int reservedWorkers,
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean singleImplementation,
    Optional<RunningPlacement> runningPlacement,
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean knowledgeDisabled,
    Boolean showWhip,
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean markReadyByDefault,
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean skipDesignByDefault,
    Boolean aiTestsByDefault,
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean aiOnlyTesting,
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean editTicketDrafts,
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean quickRegister,
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean publishBlog,
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean includeBlogDetails,
    Optional<Integer> recoveryTimeoutSeconds,
    Optional<BoardCacheDbo> cacheSeconds,
    Optional<Integer> hookTimeoutSeconds,
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean automaticDeployment,
    Optional<Integer> deploymentMinutes) {
  public static final int DEFAULT_DEPLOYMENT_MINUTES = 10;

  public BoardSettingsDbo {
    workspacePoolSize = Objects.requireNonNullElse(workspacePoolSize, Optional.empty());
    if (workspacePoolSize.orElse(1) < 0) {
      throw new IllegalArgumentException("Workspace pool size must be zero or greater.");
    }
    deploymentMinutes = Objects.requireNonNullElse(deploymentMinutes, Optional.empty());
    if (deploymentMinutes.orElse(DEFAULT_DEPLOYMENT_MINUTES) < 1) {
      throw new InvalidSetting("deploymentMinutes",
          "Deployment interval must be at least one whole minute.");
    }
    showWhip = Objects.requireNonNullElse(showWhip, true);
    aiTestsByDefault = Objects.requireNonNullElse(aiTestsByDefault, true);
    writeParallelism = Objects.requireNonNullElse(writeParallelism, Optional.empty());
    readOnlyParallelism = Objects.requireNonNullElse(readOnlyParallelism, Optional.empty());
    maxResourceLeases = Objects.requireNonNullElse(maxResourceLeases, Optional.empty());
    maxFactCharacters = Objects.requireNonNullElse(maxFactCharacters, Optional.empty());
    if (maxFactCharacters.orElse(1) < 1) {
      throw new InvalidSetting("maxFactCharacters",
          "Maximum fact length must be at least one character.");
    }
    suggestedClassificationEngine =
        Objects.requireNonNullElse(suggestedClassificationEngine, Optional.empty());
    suggestedDesignEngine = Objects.requireNonNullElse(suggestedDesignEngine, Optional.empty());
    suggestedImplementationEngine =
        Objects.requireNonNullElse(suggestedImplementationEngine, Optional.empty());
    suggestedInvestigationEngine =
        Objects.requireNonNullElse(suggestedInvestigationEngine, Optional.empty());
    suggestedInvestigationInterviewEngine =
        Objects.requireNonNullElse(suggestedInvestigationInterviewEngine, Optional.empty());
    suggestedMergeEngine = Objects.requireNonNullElse(suggestedMergeEngine, Optional.empty());
    suggestedWithdrawTicketEngine =
        Objects.requireNonNullElse(suggestedWithdrawTicketEngine, Optional.empty());
    testingBranch = Objects.requireNonNullElse(testingBranch, Optional.empty());
    runningPlacement = Objects.requireNonNullElse(runningPlacement, Optional.empty());
    recoveryTimeoutSeconds = Objects.requireNonNullElse(recoveryTimeoutSeconds, Optional.empty());
    cacheSeconds = Objects.requireNonNullElse(cacheSeconds, Optional.empty());
    hookTimeoutSeconds = Objects.requireNonNullElse(hookTimeoutSeconds, Optional.empty());
  }

  public BoardBranches branches() {
    return new BoardBranches(testingBranch);
  }

  public int idleWorkspaceLimit() {
    return workspacePoolSize.orElse(1);
  }

  public int factLimit() {
    return maxFactCharacters.orElse(MemoryDbo.DEFAULT_MAX_FACT_CHARACTERS);
  }
}
