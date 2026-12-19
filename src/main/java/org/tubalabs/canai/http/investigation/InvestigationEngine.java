package org.tubalabs.canai.http.investigation;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRegistry;

/** Only model and effort are editable. Settings determine the investigation harness. */
record InvestigationEngine(EngineChoice suggested, List<AIModel> models) {
  static InvestigationEngine from(EngineChoice suggested, HarnessRegistry harnesses) {
    final Stream<AIModel> available = harnesses.find(suggested.harness()).stream()
        .flatMap(harness -> harness.supportedChoices().stream())
        .map(EngineChoice::mode).filter(Objects::nonNull);
    return new InvestigationEngine(suggested,
        Stream.concat(available, Stream.ofNullable(suggested.mode())).distinct().toList());
  }

  EngineChoice select(String model, String effort) {
    final EngineChoice.EngineChoiceBuilder choice = suggested.toBuilder();
    if (model != null) {
      choice.mode(model.isEmpty() ? null : models.stream()
          .filter(item -> item.modelName().equals(model)).findFirst()
          .orElseThrow(() -> new IllegalArgumentException("Choose a model from the list.")));
    }
    if (effort != null) {
      try {
        choice.effort(effort.isEmpty() ? null : AIEffort.valueOf(effort));
      } catch (final IllegalArgumentException e) {
        throw new IllegalArgumentException("Choose an effort from the list.", e);
      }
    }
    return choice.build();
  }
}
