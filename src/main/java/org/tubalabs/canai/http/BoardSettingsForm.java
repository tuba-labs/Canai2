package org.tubalabs.canai.http;

import java.util.Objects;
import java.util.Optional;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.RunningPlacement;

record BoardSettingsForm(
    Integer writeParallelism,
    Integer readOnlyParallelism,
    Integer maxResourceLeases,
    Integer maxFactCharacters,
    Integer recoveryTimeoutSeconds,
    Integer hookTimeoutSeconds,
    EngineChoiceForm designEngine,
    EngineChoiceForm implementationEngine,
    EngineChoiceForm investigationEngine,
    EngineChoiceForm mergeEngine,
    EngineChoiceForm withdrawTicketEngine,
    Boolean markReadyByDefault,
    Boolean skipDesignByDefault,
    Boolean publishBlog,
    Boolean includeBlogDetails,
    String testingBranch,
    String deploymentBranch,
    RunningPlacement runningPlacement) {
  BoardSettingsForm {
    designEngine = Objects.requireNonNullElse(designEngine, EngineChoiceForm.EMPTY);
    implementationEngine = Objects.requireNonNullElse(
        implementationEngine, EngineChoiceForm.EMPTY);
    investigationEngine = Objects.requireNonNullElse(investigationEngine, EngineChoiceForm.EMPTY);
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
        EngineChoiceForm.from(values.suggestedDesignEngine()),
        EngineChoiceForm.from(values.suggestedImplementationEngine()),
        EngineChoiceForm.from(values.suggestedInvestigationEngine()),
        EngineChoiceForm.from(values.suggestedMergeEngine()),
        EngineChoiceForm.from(values.suggestedWithdrawTicketEngine()),
        values.markReadyByDefault(),
        values.skipDesignByDefault(),
        values.publishBlog(),
        values.includeBlogDetails(),
        values.testingBranch().orElse(""),
        values.deploymentBranch().orElse(""),
        values.runningPlacement().orElse(RunningPlacement.SWIMLANE));
  }

  BoardSettingsDbo toSettings(boolean boardOverrides) {
    return BoardSettingsDbo.builder()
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
        .suggestedDesignEngine(designEngine.toChoice(boardOverrides))
        .suggestedImplementationEngine(implementationEngine.toChoice(boardOverrides))
        .suggestedInvestigationEngine(investigationEngine.toChoice(boardOverrides))
        .suggestedMergeEngine(mergeEngine.toChoice(boardOverrides))
        .suggestedWithdrawTicketEngine(withdrawTicketEngine.toChoice(boardOverrides))
        .markReadyByDefault(boardOverrides && Boolean.TRUE.equals(markReadyByDefault))
        .skipDesignByDefault(boardOverrides && Boolean.TRUE.equals(skipDesignByDefault))
        .publishBlog(boardOverrides && Boolean.TRUE.equals(publishBlog))
        .includeBlogDetails(boardOverrides && Boolean.TRUE.equals(includeBlogDetails))
        .testingBranch(boardOverrides ? branch(testingBranch) : Optional.empty())
        .deploymentBranch(boardOverrides ? branch(deploymentBranch) : Optional.empty())
        .runningPlacement(boardOverrides ? Optional.ofNullable(runningPlacement) : Optional.empty())
        .build();
  }

  private static Optional<String> branch(String name) {
    return Optional.ofNullable(name).map(String::strip).filter(value -> !value.isEmpty());
  }
}
