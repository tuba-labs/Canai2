package org.tubalabs.canai.app.report.site;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.github.GitHubRepository;

class HomepageTest {
  @Test
  void suppliesReadyToServeFilesForThePagesRoot() throws IOException {
    final Map<String, String> files = Homepage.sources(new GitHubRepository("Team", "Summit"));
    assertThat(files).containsOnlyKeys("index.html", "style.css", "canai-site.txt", ".nojekyll");
    assertThat(files.get("index.html")).contains("Summit", "github.com/Team/Summit",
        "devblog/", "<nav").doesNotContain("@owner@", "@project@", "<!-- navigation -->");
  }
}
