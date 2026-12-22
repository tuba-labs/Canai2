package org.tubalabs.canai.app.report.site;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BlogSettingsDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.HomepageLink;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.integration.github.GitHubRepository;
import org.tubalabs.canai.integration.github.HomepageReview;
import org.tubalabs.canai.integration.github.WebsiteRepository;

class HomepageTest {
  @Test
  void usesSavedSiteAndOnlyTheChosenApplicationLinks() throws IOException {
    final GitHubRepository target = new GitHubRepository("Web", "News");
    final BoardBaseDbo board = new BoardBaseDbo("team", "Summit",
        "git@github.com:Team/Summit.git", null);
    final BoardSettingsManager settings = mock(BoardSettingsManager.class);
    final WebsiteRepository website = mock(WebsiteRepository.class);
    when(settings.branchLock(board)).thenReturn(new Object());
    when(settings.loadBranches(board)).thenReturn(new BoardBranches(Optional.of("qa/v2#1")));
    final Homepage homepage = new Homepage(settings, website);
    assertThat(HomepageLink.values()).hasSize(4);
    for (final HomepageLink option : HomepageLink.values()) {
      final String custom = "https://example.org/path?a=1&b=2";
      when(settings.blog(board)).thenReturn(new BlogSettingsDbo(board.gitPath(), true, false,
          true, Optional.empty(), Optional.of(target.cloneUrl()), option, option.validate(custom)));
      final Map<String, String> files = download(homepage, board);
      final String html = files.get("website/index.html");
      assertThat(html).contains("Web", "News", "href=\"devblog/\"")
          .doesNotContain("github.com/Web", "@repository-link@", "/commits");
      final String root = "https://github.com/Team/Summit";
      switch (option) {
        case TESTING -> assertThat(html).contains(root + "/tree/qa/v2%231");
        case SOURCE -> assertThat(html).contains(root + "\"").doesNotContain("/tree/");
        case NONE -> assertThat(html).doesNotContain("github.com", "https://");
        case OTHER -> assertThat(html).contains("https://example.org/path?a=1&amp;b=2")
            .doesNotContain("github.com");
      }
      final HomepageReview review = new HomepageReview("Web/News", "main", "sha", List.of());
      homepage.review(board);
      homepage.install(board, Optional.empty());
      homepage.install(board, Optional.of(review));
      verify(website).review(target, files);
      verify(website).install(target, files, Optional.empty());
      verify(website).install(target, files, Optional.of(review));
    }
  }

  @Test
  void downloadsExactlyTheInstalledBundle() throws IOException {
    final GitHubRepository repo = new GitHubRepository("Team", "Summit");
    final BoardBaseDbo board = new BoardBaseDbo("team", "Summit", repo.cloneUrl(), null);
    final BoardSettingsManager settings = mock(BoardSettingsManager.class);
    final WebsiteRepository website = mock(WebsiteRepository.class);
    when(settings.branchLock(board)).thenReturn(new Object());
    when(settings.blog(board)).thenReturn(new BlogSettingsDbo(repo.cloneUrl(), true, false, true,
        Optional.empty()));
    final Homepage homepage = new Homepage(settings, website);
    final Map<String, String> files = download(homepage, board);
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

  private Map<String, String> download(Homepage homepage, BoardBaseDbo board) throws IOException {
    final Map<String, String> files = new LinkedHashMap<>();
    try (final ZipInputStream zip =
        new ZipInputStream(new ByteArrayInputStream(homepage.download(board)))) {
      for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
        files.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
      }
    }
    return files;
  }
}
