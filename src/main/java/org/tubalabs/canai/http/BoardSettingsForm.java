package org.tubalabs.canai.http;

import java.util.Objects;
import java.util.Optional;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.RunningPlacement;

record BoardSettingsForm(
    Integer writeParallelism,
    Integer readOnlyParallelism,
    Integer maxResourceLeases,
    Integer maxFactCharacters,
    Integer recoveryTimeoutSeconds,
    Integer hookTimeoutSeconds,
    Boolean automaticDeployment,
    Integer deploymentMinutes,
    EngineChoiceForm classificationEngine,
    EngineChoiceForm designEngine,
    EngineChoiceForm implementationEngine,
    EngineChoiceForm investigationEngine,
    EngineChoiceForm investigationInterviewEngine,
    EngineChoiceForm mergeEngine,
    EngineChoiceForm withdrawTicketEngine,
    Boolean markReadyByDefault,
    Boolean skipDesignByDefault,
    Boolean aiTestsByDefault,
    Boolean aiOnlyTesting,
    Boolean editTicketDrafts,
    Boolean quickRegister,
    String testingBranch,
    Integer workspacePoolSize,
    Integer reservedWorkers,
    Boolean singleImplementation,
    RunningPlacement runningPlacement,
    Boolean showWhip) {
  BoardSettingsForm {
    classificationEngine = Objects.requireNonNullElse(classificationEngine, EngineChoiceForm.EMPTY);
    designEngine = Objects.requireNonNullElse(designEngine, EngineChoiceForm.EMPTY);
    implementationEngine = Objects.requireNonNullElse(
        implementationEngine, EngineChoiceForm.EMPTY);
    investigationEngine = Objects.requireNonNullElse(investigationEngine, EngineChoiceForm.EMPTY);
    investigationInterviewEngine = Objects.requireNonNullElse(
        investigationInterviewEngine, EngineChoiceForm.EMPTY);
    mergeEngine = Objects.requireNonNullElse(mergeEngine, EngineChoiceForm.EMPTY);
    withdrawTicketEngine = Objects.requireNonNullElse(withdrawTicketEngine, EngineChoiceForm.EMPTY);
  }

  static BoardSettingsForm from(Optional<BoardSettingsDbo> settings) {
    final BoardSettingsDbo values = settings.orElseGet(() -> BoardSettingsDbo.builder().build());
    return new BoardSettingsForm(
        values.writeParallelism().orElse(null),
        values.readOnlyParallelism().orElse(null),
        values.maxResourceLeases().orElse(null),
        values.maxFactCharacters().orElse(null),
        values.recoveryTimeoutSeconds().orElse(null),
        values.hookTimeoutSeconds().orElse(null),
        values.automaticDeployment(),
        values.deploymentMinutes().orElse(BoardSettingsDbo.DEFAULT_DEPLOYMENT_MINUTES),
        EngineChoiceForm.from(values.suggestedClassificationEngine()),
        EngineChoiceForm.from(values.suggestedDesignEngine()),
        EngineChoiceForm.from(values.suggestedImplementationEngine()),
        EngineChoiceForm.from(values.suggestedInvestigationEngine()),
        EngineChoiceForm.from(values.suggestedInvestigationInterviewEngine()),
        EngineChoiceForm.from(values.suggestedMergeEngine()),
        EngineChoiceForm.from(values.suggestedWithdrawTicketEngine()),
        values.markReadyByDefault(),
        values.skipDesignByDefault(),
        values.aiTestsByDefault(),
        values.aiOnlyTesting(),
        values.editTicketDrafts(),
        values.quickRegister(),
        values.testingBranch().orElse(""),
        Math.min(values.idleWorkspaceLimit(), BoardSettingsManager.MAX_PARALLELISM),
        values.reservedWorkers(),
        values.singleImplementation(),
        values.runningPlacement().orElse(RunningPlacement.SWIMLANE),
        values.showWhip());
  }

  BoardSettingsDbo toSettings(boolean boardOverrides) {
    if (!boardOverrides && automaticDeployment != null && deploymentMinutes == null) {
      throw new InvalidSetting("deploymentMinutes", "Enter a deployment interval in whole minutes.");
    }
    return BoardSettingsDbo.builder()
        .automaticDeployment(!boardOverrides && Boolean.TRUE.equals(automaticDeployment))
        .deploymentMinutes(boardOverrides ? Optional.empty()
            : Optional.ofNullable(deploymentMinutes))
        .writeParallelism(boardOverrides ? Optional.empty() : Optional.ofNullable(
            writeParallelism))
        .readOnlyParallelism(boardOverrides ? Optional.empty() : Optional.ofNullable(
            readOnlyParallelism))
        .maxResourceLeases(boardOverrides ? Optional.empty() : Optional.ofNullable(
            maxResourceLeases))
        .maxFactCharacters(boardOverrides ? Optional.ofNullable(maxFactCharacters)
            : Optional.empty())
        .recoveryTimeoutSeconds(Optional.ofNullable(recoveryTimeoutSeconds))
        .hookTimeoutSeconds(boardOverrides ? Optional.empty() : Optional.ofNullable(
            hookTimeoutSeconds))
        .suggestedClassificationEngine(classificationEngine.toChoice(boardOverrides))
        .suggestedDesignEngine(designEngine.toChoice(boardOverrides))
        .suggestedImplementationEngine(implementationEngine.toChoice(boardOverrides))
        .suggestedInvestigationEngine(investigationEngine.toChoice(boardOverrides))
        .suggestedInvestigationInterviewEngine(investigationInterviewEngine.toChoice(true))
        .suggestedMergeEngine(mergeEngine.toChoice(boardOverrides))
        .suggestedWithdrawTicketEngine(withdrawTicketEngine.toChoice(boardOverrides))
        .markReadyByDefault(boardOverrides && Boolean.TRUE.equals(markReadyByDefault))
        .skipDesignByDefault(boardOverrides && Boolean.TRUE.equals(skipDesignByDefault))
        .aiTestsByDefault(!boardOverrides || !Boolean.FALSE.equals(aiTestsByDefault))
        .aiOnlyTesting(boardOverrides && Boolean.TRUE.equals(aiOnlyTesting))
        .editTicketDrafts(boardOverrides && Boolean.TRUE.equals(editTicketDrafts))
        .quickRegister(boardOverrides && Boolean.TRUE.equals(quickRegister))
        .workspacePoolSize(boardOverrides ? Optional.ofNullable(workspacePoolSize)
            : Optional.empty())
        .reservedWorkers(boardOverrides && reservedWorkers != null ? reservedWorkers : 0)
        .singleImplementation(boardOverrides && Boolean.TRUE.equals(singleImplementation))
        .testingBranch(boardOverrides ? branch(testingBranch) : Optional.empty())
        .runningPlacement(boardOverrides ? Optional.ofNullable(runningPlacement) : Optional.empty())
        .showWhip(!boardOverrides || !Boolean.FALSE.equals(showWhip))
        .build();
  }

  private static Optional<String> branch(String name) {
    return Optional.ofNullable(name).map(String::strip).filter(value -> !value.isEmpty());
  }
}
