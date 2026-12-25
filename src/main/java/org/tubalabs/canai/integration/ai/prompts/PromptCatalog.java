package org.tubalabs.canai.integration.ai.prompts;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.ai.prompts.template.PromptFragments;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate.Origin;

@Component
public final class PromptCatalog {
  private final Map<PromptType, PromptDefinition> definitions = new EnumMap<>(PromptType.class);
  private final Map<PromptType, PromptTemplate> defaults = new EnumMap<>(PromptType.class);

  public PromptCatalog(List<PromptDefinition> operations) throws IOException {
    for (final PromptDefinition definition : operations) {
      final PromptType type = definition.type();
      if (definitions.putIfAbsent(type, definition) != null
          || type.fragment() != definition.replyKind().isEmpty()) {
        throw new IllegalStateException("Invalid or duplicate prompt definition for " + type);
      }
    }
    for (final PromptType type : PromptType.values()) {
      if (type.fragment()) {
        definitions.putIfAbsent(type, PromptDefinition.fragment(type));
      }
    }
    for (final PromptType type : types()) {
      final ClassPathResource resource = new ClassPathResource("prompts/" + type.resource());
      defaults.put(type, new PromptTemplate(type, Origin.BUNDLED,
          resource.getContentAsString(StandardCharsets.UTF_8)));
    }
  }

  public String productCriteria() {
    return bundled(PromptType.PRODUCT_KNOWLEDGE).text().strip();
  }

  public String instructions(PromptType type) throws IOException {
    return new PromptFragments(this::bundled).prefix(type, true, false);
  }

  public List<PromptType> types() {
    return List.copyOf(definitions.keySet());
  }

  public List<PromptType> operations() {
    return definitions.values().stream().filter(entry -> entry.replyKind().isPresent())
        .map(PromptDefinition::type).toList();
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
