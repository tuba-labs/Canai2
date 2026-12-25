package org.tubalabs.canai.app.settings.pricing;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.prompts.AppPromptService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.submission.AppPromptWarnings;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.quota.HarnessQuota;
import org.tubalabs.canai.integration.ai.quota.HarnessQuotaCache;

@Service
@RequiredArgsConstructor
public class RateSuggestionService {
  private final ModelPricingService pricing;
  private final AppPromptWarnings appWarnings;
  private final HarnessQuotaCache quotas;
  private final CanaiRuntimeDirectory runtime;
  private final AppPromptService prompts;
  private final ObjectMapper json;
  private final HarnessRunManager runs;

  public RateSuggestion suggest(String id, String model, Consumer<HarnessProgress> updates)
      throws IOException {
    final Harness harness = pricing.requireChoice(id, model);
    if (!harness.enabled()) {
      throw new AgentException("Unavailable harness.");
    }
    final String subscription = quotas.remaining(harness).stream()
        .filter(HarnessQuota.Percent.class::isInstance).map(HarnessQuota.Percent.class::cast)
        .flatMap(quota -> quota.account().subscription().stream())
        .filter(value -> !value.isBlank()).findFirst()
        .orElseThrow(() -> new AgentException("Subscription unavailable."));
    final List<String> models = harness.supportedChoices().stream().map(EngineChoice::mode)
        .filter(Objects::nonNull).map(AIModel::modelName).distinct().toList();
    final String prompt = prompts.modelPricing(json.writeValueAsString(Map.of(
        "harness", id, "model", model, "availableModels", models, "subscription", subscription)));
    final Path directory = runtime.runs().resolve("pricing")
        .resolve(UUID.randomUUID().toString());
    final Path workspace = Files.createDirectories(directory.resolve("workspace"));
    final EngineChoice choice = new EngineChoice(id, model.isEmpty() ? null : new AIModel(model),
        null);
    final Duration timeout = harness.runTimeout();
    final HarnessRequest request = new HarnessRequest(choice, prompt, workspace, directory,
        HarnessRequest.Access.READ_ONLY, updates);
    final HarnessRun run = runs.start(harness, request);
    appWarnings.pricing(request);
    final String reply;
    try {
      reply = HarnessRun.await(run, timeout).response();
    } catch (final AgentException e) {
      runs.cancel(run);
      throw e;
    }
    return RateSuggestion.parse(json, reply, id, model);
  }
}
