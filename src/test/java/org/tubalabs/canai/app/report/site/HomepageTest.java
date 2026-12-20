package org.tubalabs.canai.app.report.site;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BlogSettingsDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.github.GitHubRepository;
import org.tubalabs.canai.integration.github.WebsiteRepository;

class HomepageTest {
  @Test
  void downloadsExactlyTheInstalledBundle() throws IOException {
    final GitHubRepository repo = new GitHubRepository("Team", "Summit");
    final BoardBaseDbo board = new BoardBaseDbo("team", "Summit", repo.cloneUrl(), null);
    final BoardSettingsManager settings = mock(BoardSettingsManager.class);
    final WebsiteRepository website = mock(WebsiteRepository.class);
    when(settings.blog(board)).thenReturn(new BlogSettingsDbo(repo.cloneUrl(), true, false, true,
        Optional.empty()));
    final Homepage homepage = new Homepage(settings, website);
    final Map<String, String> files = new LinkedHashMap<>();
    try (final ZipInputStream zip =
        new ZipInputStream(new ByteArrayInputStream(homepage.download(board)))) {
      for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
        files.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
      }
    }
    assertThat(files).containsOnlyKeys("website/index.html", "website/style.css",
        "website/build.mjs", "website/canai-site.txt", ".github/workflows/canai-pages.yml");
    assertThat(files.get("website/index.html")).contains("Summit", "github.com/Team/Summit",
        "devblog/", "<!-- navigation -->", "<!-- latest-updates -->");
    assertThat(files.get(".github/workflows/canai-pages.yml")).contains("push:", "website/**",
        "repository_dispatch:", "canai-blog", "workflow_dispatch:",
        "node project/website/build.mjs");
    homepage.install(board, Optional.empty());
    verify(website).install(repo, files, Optional.empty());
  }
}
