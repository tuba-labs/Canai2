package org.tubalabs.canai.app.settings;

import java.util.Comparator;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.TokenCost;

@Component
@RequiredArgsConstructor
class BoardEngineSettings {
  private final HarnessRegistry harnesses;

  BoardSettingsDbo completeDefaults(BoardSettingsDbo settings) {
    return harnesses.onlyId().map(harness -> settings.toBuilder()
        .suggestedClassificationEngine(settings.suggestedClassificationEngine()
            .map(choice -> inheritHarness(choice, harness)).or(() -> lightweight(harness)))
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

  private Optional<EngineChoice> lightweight(String id) {
    final Harness harness = harnesses.find(id).orElseThrow();
    final EngineChoice fallback = new EngineChoice(id, null, null);
    try {
      return harness.supportedChoices().stream()
          .flatMap(choice -> harness.cost(choice).stream().map(rate -> new Priced(choice, rate)))
          .min(Comparator.comparing(item -> item.rate().costPerInputToken()))
          .map(item -> item.choice().toBuilder().effort(AIEffort.LOW).build())
          .or(() -> Optional.of(fallback));
    } catch (final AgentException unavailable) {
      return Optional.of(fallback);
    }
  }

  private record Priced(EngineChoice choice, TokenCost rate) {
  }

  void validate(BoardSettingsDbo settings, boolean required) {
    validate("designEngine", "design", settings.suggestedDesignEngine(), required);
    validate("implementationEngine", "implementation", settings.suggestedImplementationEngine(),
        required);
    validate("investigationEngine", "investigation", settings.suggestedInvestigationEngine(),
        required);
    final Optional<EngineChoice> interview = settings.suggestedInvestigationInterviewEngine();
    validate("investigationInterviewEngine", "investigation interview", interview,
        interview.isPresent());
    validate("mergeEngine", "revert", settings.suggestedMergeEngine(), false);
    validate("withdrawTicketEngine", "ticket withdrawal", settings.suggestedWithdrawTicketEngine(),
        required);
    final Optional<EngineChoice> classifier = settings.suggestedClassificationEngine();
    validate("classificationEngine", "ticket categorization", classifier,
        required && classifier.isPresent());
  }

  static Optional<EngineChoice> overlay(Optional<EngineChoice> defaults,
      Optional<EngineChoice> override) {
    return override.map(choice -> inheritHarness(choice, defaults.map(EngineChoice::harness)
        .orElse(null))).or(() -> defaults);
  }

  private void validate(String field, String stage, Optional<EngineChoice> choice,
      boolean required) {
    final Optional<String> selected = choice.map(EngineChoice::harness);
    if ((required || selected.isPresent()) && selected.flatMap(harnesses::find).isEmpty()) {
      throw new InvalidSetting(field + ".harness",
          "Choose a registered harness for " + stage + ".");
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
