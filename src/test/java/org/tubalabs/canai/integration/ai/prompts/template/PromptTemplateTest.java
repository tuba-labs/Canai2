package org.tubalabs.canai.integration.ai.prompts.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate.Origin;

class PromptTemplateTest {
  @Test
  void substitutionsAreLiteralSinglePassAndKeepIndentation() {
    final PromptTemplate template = new PromptTemplate(PromptType.DESIGN, Origin.BOARD,
        "Value\n  ${ticket.description}\n${ticket.priority} ${ticket.priority} $$${ticket.title}");
    assertThat(template.variables()).containsExactly("ticket.description", "ticket.priority",
        "ticket.title");
    assertThat(template.render(Map.of("ticket.description", "line\n${allCategories} $5\\x",
        "ticket.priority", "HIGH", "ticket.title", "x")))
        .isEqualTo("Value\n  line\n  ${allCategories} $5\\x\nHIGH HIGH $x");
  }

  @Test
  void invalidPathsAndUnterminatedOrInapplicableVariablesIdentifyTheSource() {
    for (final String text : new String[]{"x ${ticket.}", "x ${ticket.priority", "x ${}",
        "x ${ticket.class}", "x ${categoryText}", "x ${fullTicket.unknown}"}) {
      assertThatThrownBy(() -> new PromptTemplate(PromptType.DESIGN, Origin.APP, text))
          .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("APP prompt DESIGN")
          .hasMessageContaining("character 3");
    }
    assertThatThrownBy(() -> new PromptTemplate(PromptType.CATEGORY_CHECK, Origin.BOARD,
        "${ticket}")).isInstanceOf(IllegalArgumentException.class);
  }
}
