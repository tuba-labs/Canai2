package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.TokenCost;

@Service
@RequiredArgsConstructor
public class ModelPricingService {
  private final CanaiRuntimeDirectory runtime;
  private final YamlSettingsStore store;
  private final HarnessRegistry harnesses;
  private final AtomicLong revision = new AtomicLong();

  public long revision() {
    return revision.get();
  }

  public Harness requireChoice(String id, String model) {
    final String message = "Choose a registered harness and model.";
    final Harness harness = harnesses.find(id)
        .orElseThrow(() -> new InvalidSetting("harness", message));
    if (!model.isEmpty() && harness.supportedChoices().stream().map(EngineChoice::mode)
        .noneMatch(new AIModel(model)::equals)) {
      throw new InvalidSetting("model", message);
    }
    return harness;
  }

  public void save(ModelPricingDbo pricing) throws IOException {
    requireChoice(pricing.harness(), pricing.model());
    store.save(file(pricing.harness(), pricing.model()), pricing);
    revision.incrementAndGet();
  }

  public Optional<TokenCost> cost(String id, String model) throws IOException {
    final Optional<ModelPricingDbo> saved = store.load(file(id, model), ModelPricingDbo.class);
    if (saved.isPresent()) {
      final ModelPricingDbo value = saved.orElseThrow();
      if (!value.harness().equals(id) || !value.model().equals(model)) {
        throw new IOException("Unexpected model pricing key.");
      }
      return Optional.of(value.cost());
    }
    if (model.isEmpty()) {
      return Optional.empty();
    }
    return harnesses.find(id).flatMap(harness ->
        harness.cost(new EngineChoice(id, new AIModel(model), null)));
  }

  private Path file(String id, String model) {
    final UUID key = UUID.nameUUIDFromBytes((id + "\0" + model).getBytes(StandardCharsets.UTF_8));
    return runtime.path().resolve("model-pricing").resolve(key + ".yml");
  }
}
