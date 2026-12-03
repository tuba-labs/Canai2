package org.tubalabs.canai.board.prompts.context;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.template.PromptVariables;

/** Renders the editor reference from a fictional ticket using the same rules as a live prompt. */
@Component
public final class PromptPlaceholderHelp {
  private final JsonNode descriptions;
  private final JsonNode example;

  public PromptPlaceholderHelp() throws IOException {
    final ClassPathResource resource = new ClassPathResource("prompts/placeholder-help.yml");
    try (final InputStream input = resource.getInputStream()) {
      final JsonNode help = PromptYaml.YAML.readTree(input);
      descriptions = help.required("descriptions");
      example = help.required("example");
    }
  }

  public List<Entry> forType(PromptType type) {
    final PromptContextValues values = new PromptContextValues(example::required);
    return PromptVariables.forType(type).stream().map(name -> new Entry("${" + name + "}",
        descriptions.required(PromptContextValues.sourceName(name)).textValue(),
        values.render(name))).toList();
  }

  public record Entry(String token, String description, String example) {
  }
}
