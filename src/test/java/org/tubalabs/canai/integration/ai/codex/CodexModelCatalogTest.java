package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;

class CodexModelCatalogTest {
  @TempDir
  Path directory;

  @Test
  void publishesVisibleChoicesFromTheConfiguredCodexHome() throws IOException {
    Files.writeString(directory.resolve("models_cache.json"), """
        {"models":[
          {"slug":"gpt-6.2-sol","visibility":"list"},
          {"slug":"internal-fixture","visibility":"hide"},
          {"slug":"gpt-6.2-astra","visibility":"list"},
          {"slug":"gpt-6.2-sol","visibility":"list"}
        ]}
        """);
    final ObjectMapper json = new ObjectMapper();
    final CodexModelCatalog catalog = new CodexModelCatalog(json, directory.toString(), "");
    final CodexHarness harness = new CodexHarness(mock(CodexCli.class), json, catalog);

    assertThat(harness.supportedChoices()).containsExactly(
        new EngineChoice("codex", new AIModel("gpt-6.2-sol"), null),
        new EngineChoice("codex", new AIModel("gpt-6.2-astra"), null));
  }

  @Test
  void offersDocumentedModelsBeforeCodexCreatesACache() {
    final CodexModelCatalog catalog = new CodexModelCatalog(
        new ObjectMapper(), "", directory.toString());

    assertThat(catalog.models()).contains(new AIModel("gpt-6.2-sol"));
  }
}
