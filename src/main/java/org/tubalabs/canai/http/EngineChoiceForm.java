package org.tubalabs.canai.http;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;

public record EngineChoiceForm(Boolean configured, String harness, String model, AIEffort effort) {
  static final EngineChoiceForm EMPTY = new EngineChoiceForm(false, null, null, null);

  public static EngineChoiceForm from(Optional<EngineChoice> choice) {
    return choice.map(engine -> new EngineChoiceForm(
        true, engine.harness(), engine.mode() == null ? null : engine.mode().modelName(),
        engine.effort()))
        .orElse(EMPTY);
  }

  public Optional<EngineChoice> toChoice(boolean boardOverrides) {
    if (boardOverrides && !Boolean.TRUE.equals(configured)) {
      return Optional.empty();
    }
    final AIModel chosenModel =
        model == null || model.isBlank() ? null : new AIModel(model.strip());
    return Optional.of(new EngineChoice(harness, chosenModel, effort));
  }

  public String summary(List<Harness> harnesses) {
    final String harnessName = harnesses.stream()
        .filter(candidate -> candidate.id().equals(harness))
        .map(Harness::name)
        .findFirst()
        .orElse(harness == null ? "Choose a harness" : harness);
    return harnessName + " · " + modelAndEffort();
  }

  private String modelAndEffort() {
    if (model == null && effort == null) {
      return "Tool defaults";
    }
    final String modelLabel = model == null ? "Tool model" : model;
    return effort == null ? modelLabel
        : modelLabel + " · " + effort.name().toLowerCase(Locale.ROOT).replace('_', ' ');
  }
}
