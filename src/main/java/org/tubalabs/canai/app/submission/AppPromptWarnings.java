package org.tubalabs.canai.app.submission;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.ContextSettingsDbo;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.integration.ai.HarnessRequest;

/** Pricing has no board and cannot inherit any board's categories or settings. */
@Component
@Slf4j
public final class AppPromptWarnings {
  private final WarningStore warnings;
  private final YamlSettingsStore yaml;
  private final Path settings;

  public AppPromptWarnings(CanaiRuntimeDirectory runtime, YamlSettingsStore yaml) {
    this.yaml = yaml;
    settings = runtime.path().resolve("app-prompt-warning.yml");
    warnings = new WarningStore(runtime, "app");
  }

  public int threshold() throws IOException {
    return yaml.load(settings, ThresholdDbo.class).map(ThresholdDbo::bytes)
        .orElse(ContextSettingsDbo.DEFAULT_WARNING);
  }

  public void threshold(int bytes) throws IOException {
    yaml.save(settings, new ThresholdDbo(bytes));
  }

  public synchronized void pricing(HarnessRequest request) {
    try {
      final SubmissionSize size = SubmissionSize.measure(request, 0);
      final int limit = threshold();
      if (size.total() > limit) {
        warnings.save(size.warning("Conversation " + UUID.randomUUID(), "Model pricing", limit,
            request.prompt(), new KnowledgeSnapshot(Map.of(), Map.of()), List.of()));
      }
    } catch (final IOException | RuntimeException unavailable) {
      log.warn("App prompt measurement unavailable.");
    }
  }

  public synchronized List<PromptWarningDbo> list() throws IOException {
    return warnings.list();
  }

  public synchronized void ignore(UUID key) throws IOException {
    for (final PromptWarningDbo warning : warnings.list()) {
      if (warning.key().equals(key)) {
        warnings.save(warning.toBuilder().ignored(true).build());
      }
    }
  }

  private record ThresholdDbo(int bytes) {
    ThresholdDbo {
      if (bytes < 1) {
        throw new IllegalArgumentException("Expected a positive byte threshold.");
      }
    }
  }
}
