package org.tubalabs.canai.board.prompts;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptEngineChoice;

public final class RewriteEngines {
  private RewriteEngines() {
  }

  public static List<PromptEngineChoice> choices(HarnessRegistry registry, List<EngineChoice> current) {
    final Set<EngineChoice> choices = new LinkedHashSet<>();
    for (final Harness harness : registry.all()) {
      choices.add(new EngineChoice(harness.id(), null, null));
      choices.addAll(harness.supportedChoices());
      current.stream().filter(choice -> harness.id().equals(choice.harness()))
          .forEach(choices::add);
    }
    return choices.stream().map(PromptEngineChoice::from).toList();
  }
}
