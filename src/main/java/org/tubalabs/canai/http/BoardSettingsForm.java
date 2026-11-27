package org.tubalabs.canai.http;

import java.util.Objects;
import java.util.Optional;
import org.tubalabs.canai.board.BoardSettingsDbo;

record BoardSettingsForm(
    Boolean overrideParallelism,
    Integer maxParallelism,
    EngineChoiceForm designEngine,
    EngineChoiceForm implementationEngine,
    EngineChoiceForm mergeEngine,
    EngineChoiceForm withdrawTicketEngine) {
  BoardSettingsForm {
    designEngine = Objects.requireNonNullElse(designEngine, EngineChoiceForm.EMPTY);
    implementationEngine = Objects.requireNonNullElse(
        implementationEngine, EngineChoiceForm.EMPTY);
    mergeEngine = Objects.requireNonNullElse(mergeEngine, EngineChoiceForm.EMPTY);
    withdrawTicketEngine = Objects.requireNonNullElse(withdrawTicketEngine, EngineChoiceForm.EMPTY);
  }

  static BoardSettingsForm from(Optional<BoardSettingsDbo> settings) {
    final BoardSettingsDbo values = settings.orElseGet(() -> BoardSettingsDbo.builder().build());
    return new BoardSettingsForm(
        values.maxParallelism().isPresent(),
        values.maxParallelism().orElse(null),
        EngineChoiceForm.from(values.suggestedDesignEngine()),
        EngineChoiceForm.from(values.suggestedImplementationEngine()),
        EngineChoiceForm.from(values.suggestedMergeEngine()),
        EngineChoiceForm.from(values.suggestedWithdrawTicketEngine()));
  }

  BoardSettingsDbo toSettings(boolean boardOverrides) {
    final Integer parallelism = boardOverrides && Boolean.FALSE.equals(overrideParallelism)
        ? null : maxParallelism;
    return BoardSettingsDbo.builder()
        .maxParallelism(Optional.ofNullable(parallelism))
        .suggestedDesignEngine(designEngine.toChoice(boardOverrides))
        .suggestedImplementationEngine(implementationEngine.toChoice(boardOverrides))
        .suggestedMergeEngine(mergeEngine.toChoice(boardOverrides))
        .suggestedWithdrawTicketEngine(withdrawTicketEngine.toChoice(boardOverrides))
        .build();
  }
}
