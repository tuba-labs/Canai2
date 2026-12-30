package org.tubalabs.canai.app.settings;

import static org.tubalabs.canai.board.configuration.ConfigurationFiles.APPEARANCE;
import static org.tubalabs.canai.board.configuration.ConfigurationFiles.BASELINES;
import static org.tubalabs.canai.board.configuration.ConfigurationFiles.PROMPTS;
import static org.tubalabs.canai.board.configuration.ConfigurationFiles.SETTINGS;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.appearance.BoardAppearanceDbo;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.configuration.ConfigurationFiles;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate.Origin;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplates;
import org.tubalabs.canai.tools.RepositoryYaml;

@Component
@RequiredArgsConstructor
final class ConfigurationCodec {
  private static final YAMLMapper YAML = RepositoryYaml.builder().build();
  private static final ObjectReader STRICT = YAML.reader()
      .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
      .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
      .with(DeserializationFeature.FAIL_ON_IGNORED_PROPERTIES)
      .with(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
      .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
  private static final Set<String> OVERRIDES = Set.of("maxFactCharacters",
      "suggestedClassificationEngine", "suggestedDesignEngine", "suggestedImplementationEngine",
      "suggestedInvestigationEngine", "suggestedInvestigationInterviewEngine",
      "suggestedMergeEngine", "suggestedWithdrawTicketEngine", "testingBranch",
      "workspacePoolSize", "reservedWorkers", "singleImplementation", "runningPlacement",
      "knowledgeDisabled",
      "showWhip", "markReadyByDefault", "skipDesignByDefault", "aiTestsByDefault", "aiOnlyTesting",
      "editTicketDrafts", "quickRegister", "cacheSeconds");

  private static final Set<String> LEGACY_INTERVALS = Set.of("tickets", "knowledge", "lessons",
      "skills", "reviews", "investigations", "problems", "backgroundStatus");

  private final BoardSettingsResolver resolver;
  private final BlogSettingsStore blogs;
  private final PromptCatalog catalog;

  String settingsText(BoardSettingsDbo settings) throws IOException {
    return YAML.writeValueAsString(BoardSettingsResolver.boardFields(settings).toBuilder()
        .publishBlog(false).includeBlogDetails(false).build());
  }

  String appearanceText(BoardAppearanceDbo appearance) throws IOException {
    return YAML.writeValueAsString(appearance);
  }

  Optional<BoardSettingsDbo> settings(Map<String, String> files) throws IOException {
    if (!files.containsKey(SETTINGS)) {
      return Optional.empty();
    }
    final String text = files.get(SETTINGS);
    final JsonNode mapping = STRICT.readTree(text);
    if (mapping == null || !mapping.isObject()
        || !OVERRIDES.containsAll(mapping.properties().stream().map(Map.Entry::getKey).toList())) {
      throw new IOException("Only board overrides are allowed in board-settings.yml.");
    }
    for (final JsonNode value : mapping) {
      final JsonNode model = value.path("mode").path("modelName");
      if (!model.isMissingNode() && (!model.isTextual()
          || !model.asText().matches("[a-zA-Z0-9][a-zA-Z0-9._:/+-]*")
          || model.asText().contains("..") || model.asText().contains(":/"))) {
        throw new IOException("Expected a model identifier.");
      }
    }
    return Optional.of(readSettings(STRICT, mapping));
  }

  private BoardSettingsDbo readSettings(ObjectReader reader, JsonNode mapping) throws IOException {
    if (mapping != null && mapping.get("cacheSeconds") instanceof ObjectNode cache) {
      cache.remove(LEGACY_INTERVALS);
    }
    return reader.forType(BoardSettingsDbo.class).readValue(mapping);
  }

  BoardAppearanceDbo appearance(Map<String, String> files) throws IOException {
    if (!files.containsKey(APPEARANCE)) {
      return BoardAppearanceDbo.DEFAULT;
    }
    final BoardAppearanceDbo appearance = STRICT.forType(BoardAppearanceDbo.class)
        .readValue(files.get(APPEARANCE));
    if (appearance == null) {
      throw new IOException("Expected an appearance mapping.");
    }
    return appearance;
  }

  void upgrade(Map<String, String> legacy) throws IOException {
    final ObjectReader reader = STRICT.without(DeserializationFeature.FAIL_ON_IGNORED_PROPERTIES);
    if (legacy.containsKey(SETTINGS)) {
      final BoardSettingsDbo settings = readSettings(reader, reader.readTree(legacy.get(SETTINGS)));
      if (settings == null) {
        throw new IOException("Expected legacy board settings.");
      }
      legacy.put(SETTINGS, settingsText(settings));
    }
    if (legacy.containsKey(APPEARANCE)) {
      final BoardAppearanceDbo appearance = reader.forType(BoardAppearanceDbo.class)
          .readValue(legacy.get(APPEARANCE));
      if (appearance == null) {
        throw new IOException("Expected legacy board appearance.");
      }
      legacy.put(APPEARANCE, appearanceText(appearance));
    }
    for (final PromptType type : catalog.types()) {
      final String name = type.filename();
      if (legacy.containsKey(PROMPTS + name)) {
        legacy.putIfAbsent(BASELINES + name, catalog.bundled(type).text());
      } else {
        // An orphaned legacy baseline was never an override.
        legacy.remove(BASELINES + name);
      }
    }
  }

  void incoming(BoardBaseDbo board, Map<String, String> files) throws IOException {
    validate(board, files);
    if (settings(files).map(BoardSettingsDbo::idleWorkspaceLimit).orElse(1)
        > BoardSettingsResolver.MAX_PARALLELISM) {
      throw new IOException("Check the workspace pool size.");
    }
  }

  void validate(BoardBaseDbo board, Map<String, String> files) throws IOException {
    ConfigurationFiles.requirePairs(files.keySet());
    for (final String text : files.values()) {
      if (text.isBlank() || text.indexOf(0) >= 0
          || text.getBytes(StandardCharsets.UTF_8).length > 1024 * 1024) {
        throw new IOException("Check empty, binary or oversized configuration files.");
      }
    }
    final BoardSettingsDbo saved = settings(files)
        .orElseGet(() -> BoardSettingsDbo.builder().build());
    resolver.validate(saved, false);
    blogs.available(board).filter(BlogSettingsDbo::publish)
        .ifPresent(blog -> BoardSettingsManager.validateBranches(saved, blog));
    appearance(files);
    for (final PromptType type : catalog.types()) {
      final String text = files.get(PROMPTS + type.filename());
      if (text != null) {
        PromptTemplates.validate(type, Origin.BOARD, text);
      }
    }
  }
}
