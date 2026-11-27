package org.tubalabs.canai.http.markdown;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MarkdownRendererTest {
  private final MarkdownRenderer markdown = new MarkdownRenderer();

  @Test
  void rendersTextFormattingAndCode() {
    final String source = """
        ## Test notes

        - **First step**
        - [Read the guide](https://example.test/guide)

        ```java
        boolean ready = true;
        ```
        """;

    assertThat(markdown.render(source)).contains(
        "<h2>Test notes</h2>",
        "<li><strong>First step</strong></li>",
        "href=\"https://example.test/guide\"",
        "<pre><code class=\"language-java\">boolean ready = true;");
  }

  @Test
  void displaysImageLabelsWithoutLoadingImages() {
    final String source = """
        ![Screenshot](https://example.test/screenshot.png)

        ![Test output][attachment]

        [attachment]: ./output.png
        """;

    assertThat(markdown.render(source)).contains("<p>Screenshot</p>", "<p>Test output</p>")
        .doesNotContain("<img", "screenshot.png", "output.png");
  }

  @Test
  void escapesRawHtmlAndSanitizesLinkDestinations() {
    final String source = """
        <script>stop()</script>

        [unsafe](javascript:stop%28%29)
        """;

    assertThat(markdown.render(source)).contains("&lt;script&gt;", ">unsafe</a>")
        .doesNotContain("<script>", "href=\"javascript:");
  }
}
