package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.ai.AIModel;

@Component
@Slf4j
final class CodexModelCatalog {
  private static final List<AIModel> DEFAULT_MODELS = List.of(
      new AIModel("gpt-6.2-sol"),
      new AIModel("gpt-6.3-astra"),
      new AIModel("gpt-6.2-astra"),
      new AIModel("gpt-6.1-terra"),
      new AIModel("gpt-6.1-sol"),
      new AIModel("gpt-6-luna"));

  private final ObjectMapper json;
  private final Path cache;

  CodexModelCatalog(ObjectMapper json, @Value("${CODEX_HOME:}") String codexHome,
      @Value("${user.home}") String userHome) {
    this.json = json;
    final Path directory = codexHome.isBlank() ? Path.of(userHome, ".codex") : Path.of(codexHome);
    this.cache = directory.resolve("models_cache.json");
  }

  Path home() {
    return cache.getParent();
  }

  int window(String model) {
    try (final InputStream input = Files.newInputStream(cache)) {
      for (final JsonNode entry : json.readTree(input).path("models")) {
        if (model.equals(entry.path("slug").asText())) {
          return entry.path("context_window").asInt(0);
        }
      }
    } catch (final IOException e) {
      log.debug("No Codex window metadata.");
    }
    return DEFAULT_MODELS.contains(new AIModel(model)) ? 128000 : 0;
  }

  List<AIModel> models() {
    try (final InputStream input = Files.newInputStream(cache)) {
      final JsonNode catalog = json.readTree(input);
      final List<AIModel> models = new ArrayList<>();
      if (catalog != null) {
        for (final JsonNode entry : catalog.path("models")) {
          final String slug = entry.path("slug").asText("");
          if ("list".equals(entry.path("visibility").asText()) && !slug.isBlank()) {
            models.add(new AIModel(slug));
          }
        }
      }
      return models.isEmpty() ? DEFAULT_MODELS : models.stream().distinct().toList();
    } catch (final NoSuchFileException e) {
      return DEFAULT_MODELS;
    } catch (final IOException e) {
      log.debug("Could not read the Codex model cache", e);
      return DEFAULT_MODELS;
    }
  }
}
