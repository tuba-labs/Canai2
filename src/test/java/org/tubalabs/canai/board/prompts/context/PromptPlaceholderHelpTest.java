package org.tubalabs.canai.board.prompts.context;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.prompts.context.PromptPlaceholderHelp.Entry;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate.Origin;

class PromptPlaceholderHelpTest {
  @Test
  void everyOfferedTokenCompilesAndHasAnExplanationAndExample() throws IOException {
    final PromptPlaceholderHelp help = new PromptPlaceholderHelp();
    for (final PromptType type : PromptType.values()) {
      final List<Entry> entries = help.forType(type);
      assertThat(entries).extracting(Entry::token).doesNotHaveDuplicates();
      for (final Entry entry : entries) {
        final PromptTemplate template = new PromptTemplate(type, Origin.APP, entry.token());
        assertThat(template.variables()).as(entry.token()).hasSize(1);
        assertThat(entry.description()).as(entry.token()).isNotBlank();
        assertThat(entry.example()).as(entry.token()).isNotBlank();
      }
    }
    assertThat(help.forType(PromptType.CATEGORY_CHECK)).extracting(Entry::token)
        .containsExactly("${categoryText}", "${allCategories}");
  }

  @Test
  void examplesShowTheDifferenceBetweenBlocksAndFieldSelections() throws IOException {
    final Map<String, String> output = new PromptPlaceholderHelp().forType(PromptType.DESIGN)
        .stream().collect(Collectors.toMap(Entry::token, Entry::example));
    final JsonNode full = PromptYaml.YAML.readTree(output.get("${fullTicket}"));
    assertThat(output.get("${ticket.priority}")).isEqualTo(full.get("priority").asText());
    assertThat(output.get("${fullTicket.designEngine.model}"))
        .isEqualTo(full.at("/designEngine/model").asText());
    assertThat(PromptYaml.YAML.readTree(output.get("${ticketCategories}")).get("categories"))
        .isEqualTo(full.get("categories"));
    assertThat(PromptYaml.YAML.readTree(output.get("${interview}")).get("interviewRounds"))
        .isEqualTo(PromptYaml.YAML.readTree(output.get("${fullTicket.interviewRounds}")));
    assertThat(PromptYaml.YAML.readTree(output.get("${ticket}")).has("comments")).isFalse();
    assertThat(full.has("comments")).isTrue();
  }
}
