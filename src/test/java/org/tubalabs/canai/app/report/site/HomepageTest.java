package org.tubalabs.canai.app.report.site;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.github.GitHubRepository;

class HomepageTest {
  @Test
  void providesOwnerSourcesAndBuildWorkflowWithoutCopyingPrivateBoardData() throws IOException {
    final Map<String, String> files = Homepage.sources(new GitHubRepository("Team", "Summit"));
    assertThat(files).containsOnlyKeys("website/index.html", "website/style.css",
        "website/build.mjs", "website/canai-site.txt", ".github/workflows/canai-pages.yml");
    assertThat(files.get("website/index.html")).contains("Summit", "github.com/Team/Summit",
        "devblog/", "<!-- navigation -->").doesNotContain("@owner@", "@project@");
    assertThat(files.get(".github/workflows/canai-pages.yml")).contains("repository_dispatch:",
        "refs/heads/canai-blog", "website/**", "actions/deploy-pages", "pages: write",
        "node project/website/build.mjs blog public").doesNotContain("contents: write");
  }
}
