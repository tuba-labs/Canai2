package org.tubalabs.canai.board.ticket.template;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TemplateTextTest {
  @Test
  void replacesDistinctNamesOnceInOrderWithLiteralValues() {
    final TemplateText patterns = new TemplateText("${url} ${url}", "Change [${detail}]",
        List.of("Open ${url}", "${URL} ${view-id}", "${} ${attachment:id}"));
    assertThat(patterns.names()).containsExactly("url", "detail", "URL", "view-id");
    assertThat(patterns.firstTitleField()).contains("url");
    assertThat(new TemplateText(null, "${detail}", List.of()).firstTitleField()).isEmpty();
    final String value = "$1\\${detail}";
    final TemplateText filled = patterns.fill(Map.of("url", value, "view-id", "1"));
    assertThat(filled.title()).isEqualTo(value + " " + value);
    assertThat(filled.description()).isEqualTo("Change []");
    assertThat(filled.goals()).containsExactly("Open " + value, " 1", "${} ${attachment:id}");
    assertThat(patterns.title()).isEqualTo("${url} ${url}");
  }
}
