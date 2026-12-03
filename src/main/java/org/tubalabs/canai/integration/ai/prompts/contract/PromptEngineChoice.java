package org.tubalabs.canai.integration.ai.prompts.contract;

import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;

/** The engine tuple as published in prompt context and in the rewrite contract. */
public record PromptEngineChoice(String harness, String model, AIEffort effort) {
  public static PromptEngineChoice from(EngineChoice choice) {
    return new PromptEngineChoice(choice.harness(),
        choice.mode() == null ? null : choice.mode().modelName(), choice.effort());
  }

  public EngineChoice toChoice() {
    return new EngineChoice(harness, model == null ? null : new AIModel(model), effort);
  }
}
