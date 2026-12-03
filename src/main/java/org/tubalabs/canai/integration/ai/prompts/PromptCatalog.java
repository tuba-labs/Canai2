package org.tubalabs.canai.integration.ai.prompts;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate.Origin;

@Component
public final class PromptCatalog {
  private final Map<PromptType, PromptDefinition> definitions = new EnumMap<>(PromptType.class);
  private final Map<PromptType, PromptTemplate> defaults = new EnumMap<>(PromptType.class);

  public PromptCatalog(List<PromptDefinition> operations) throws IOException {
    for (final PromptDefinition definition : operations) {
      final PromptType type = definition.type();
      if (definitions.putIfAbsent(type, definition) != null) {
        throw new IllegalStateException("Duplicate prompt definition for " + type);
      }
      final ClassPathResource resource = new ClassPathResource("prompts/" + definition.filename());
      defaults.put(type, new PromptTemplate(type, Origin.BUNDLED,
          resource.getContentAsString(StandardCharsets.UTF_8)));
    }
  }

  public List<PromptType> types() {
    return List.copyOf(definitions.keySet());
  }

  public PromptDefinition definition(PromptType type) {
    final PromptDefinition definition = definitions.get(type);
    if (definition == null) {
      throw new IllegalArgumentException("No prompt definition for " + type);
    }
    return definition;
  }

  public PromptTemplate bundled(PromptType type) {
    return defaults.get(definition(type).type());
  }
}
