package org.tubalabs.canai.app.settings;

import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRegistry;

@Component
@RequiredArgsConstructor
class BoardEngineSettings {
  private final HarnessRegistry harnesses;

  BoardSettingsDbo completeDefaults(BoardSettingsDbo settings) {
    return harnesses.onlyId().map(harness -> settings.toBuilder()
        .suggestedDesignEngine(withDefault(settings.suggestedDesignEngine(), harness))
        .suggestedImplementationEngine(withDefault(settings.suggestedImplementationEngine(),
            harness))
        .suggestedInvestigationEngine(withDefault(settings.suggestedInvestigationEngine(),
            harness))
        .suggestedMergeEngine(withDefault(settings.suggestedMergeEngine(), harness))
        .suggestedWithdrawTicketEngine(withDefault(settings.suggestedWithdrawTicketEngine(),
            harness))
        .build()).orElse(settings);
  }

  void validate(BoardSettingsDbo settings, boolean required) {
    validate("design", settings.suggestedDesignEngine(), required);
    validate("implementation", settings.suggestedImplementationEngine(), required);
    validate("investigation", settings.suggestedInvestigationEngine(), required);
    validate("merge", settings.suggestedMergeEngine(), required);
    validate("ticket withdrawal", settings.suggestedWithdrawTicketEngine(), required);
  }

  static Optional<EngineChoice> overlay(Optional<EngineChoice> defaults,
      Optional<EngineChoice> override) {
    return override.map(choice -> inheritHarness(choice, defaults.map(EngineChoice::harness)
        .orElse(null))).or(() -> defaults);
  }

  private void validate(String stage, Optional<EngineChoice> choice, boolean required) {
    final Optional<String> selected = choice.map(EngineChoice::harness);
    if ((required || selected.isPresent()) && selected.flatMap(harnesses::find).isEmpty()) {
      throw new IllegalArgumentException("Choose a registered harness for " + stage + ".");
    }
  }

  private static Optional<EngineChoice> withDefault(Optional<EngineChoice> choice, String harness) {
    return Optional.of(choice.map(engine -> inheritHarness(engine, harness))
        .orElseGet(() -> new EngineChoice(harness, null, null)));
  }

  private static EngineChoice inheritHarness(EngineChoice choice, String harness) {
    return choice.harness() == null && harness != null
        ? choice.toBuilder().harness(harness).build() : choice;
  }
}
