package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.git.PagesBranch.Target;

@Tag("manual-integration")
class ProjectPagesIT {
  private static final String ARTICLE = "CA-261220-ABCD23.html";
  private static final Map<String, String> HOME = Map.of("index.html", "Home",
      "style.css", "Style", ".nojekyll", "", "canai-site.txt", PagesBranch.SITE_MARKER);
  private static final Map<String, byte[]> BLOG = Map.of("index.html", bytes("<nav>Log</nav>"),
      ".nojekyll", bytes(""), "blog.css", bytes("CSS"), ARTICLE, bytes("First"));
  private final PagesBranch pages = new GitPagesBranch();

  @Test
  void createsAnIndependentSiteAndKeepsOwnerEditsOnRefresh(@TempDir Path root) throws IOException {
    final GitRemote remote = repository(root);
    final Path site = root.resolve("site");
    pages.initialize(site, remote, BLOG, false);
    final String revision = pages.pendingBuild(site).orElseThrow();
    assertThat(pages.updateHomepage(site, remote, revision)).isFalse();
    assertThat(pages.installHomepage(site, remote, HOME)).isTrue();
    assertThat(pages.installHomepage(site, remote, HOME)).isFalse();
    final Path repo = Path.of(remote.url());
    assertThat(run(repo, "show", "gh-pages:index.html").output()).isEqualTo("Home");
    assertThat(run(repo, "show", "gh-pages:devblog/index.html").output()).contains("../", "Log");
    assertThat(run(repo, "rev-list", "--count", "gh-pages").output()).isEqualTo("1");
    assertThat(run(repo, "cat-file", "-e", "gh-pages:" + ARTICLE).ok()).isFalse();
    run(repo, "switch", "gh-pages").require("Edit website");
    Files.writeString(repo.resolve("index.html"), "Custom");
    Files.writeString(repo.resolve("blog.css"), "Owner stylesheet");
    Files.writeString(repo.resolve("CNAME"), "www.example.org");
    commit(repo);
    run(repo, "switch", "main").require("Return to main");
    pages.publish(site, remote, Target.INTEGRATED, "Update", Map.of(ARTICLE, bytes("New")));
    assertThatThrownBy(() -> pages.updateHomepage(site, remote, revision))
        .isInstanceOf(GitCheckoutException.class);
    final String next = pages.pendingBuild(site).orElseThrow();
    assertThat(pages.updateHomepage(site, remote, next)).isTrue();
    assertThat(pages.updateHomepage(site, remote, next)).isTrue();
    assertThat(pages.installHomepage(site, remote, HOME)).isFalse();
    assertThat(run(repo, "rev-list", "--count", "gh-pages").output()).isEqualTo("3");
    assertThat(run(repo, "show", "gh-pages:index.html").output()).isEqualTo("Custom");
    assertThat(run(repo, "show", "gh-pages:blog.css").output()).isEqualTo("Owner stylesheet");
    assertThat(run(repo, "cat-file", "-e", "gh-pages:" + ARTICLE).ok()).isFalse();
    assertThat(run(repo, "show", "gh-pages:CNAME").output()).isEqualTo("www.example.org");
    assertThat(run(repo, "show", "gh-pages:devblog/" + ARTICLE).output()).isEqualTo("New");
    assertThat(run(repo, "ls-tree", "--name-only", "main").output()).isEqualTo("source.txt");
    assertThat(run(repo, "cat-file", "-e", "gh-pages:source.txt").ok()).isFalse();
  }

  @Test
  void migratesOnlyTheConfirmedStandaloneSiteAndKeepsItsLinks(@TempDir Path root)
      throws IOException {
    final GitRemote remote = repository(root);
    final Path site = root.resolve("site");
    pages.publish(site, remote, Target.STANDALONE, "Original", BLOG);
    pages.initialize(site, remote, Map.of(), true);
    assertThat(pages.installHomepage(site, remote, HOME)).isTrue();
    pages.publish(site, remote, Target.INTEGRATED, "Correction", Map.of(ARTICLE, bytes("Second")));
    assertThat(pages.updateHomepage(site, remote, pages.pendingBuild(site).orElseThrow())).isTrue();
    final Path repo = Path.of(remote.url());
    assertThat(run(repo, "show", "gh-pages:index.html").output()).isEqualTo("Home");
    assertThat(run(repo, "show", "gh-pages:" + ARTICLE).output()).isEqualTo("Second");
    assertThat(run(repo, "show", "gh-pages:devblog/" + ARTICLE).output()).isEqualTo("Second");
    assertThat(run(repo, "show", "gh-pages~2:" + ARTICLE).output()).isEqualTo("First");
  }

  @Test
  void leavesUnrelatedSitesAlone(@TempDir Path root) throws IOException {
    final GitRemote remote = repository(root);
    final Path repo = Path.of(remote.url());
    final Path site = root.resolve("site");
    run(repo, "branch", "gh-pages").require("Existing site");
    pages.initialize(site, remote, BLOG, false);
    assertThatThrownBy(() -> pages.installHomepage(site, remote, HOME))
        .isInstanceOf(GitCheckoutException.class).hasMessageContaining("conflicts");
    assertThat(pages.updateHomepage(site, remote, pages.pendingBuild(site).orElseThrow())).isFalse();
    assertThat(run(repo, "rev-parse", "gh-pages").output())
        .isEqualTo(run(repo, "rev-parse", "main").output());
  }

  private GitRemote repository(Path root) throws IOException {
    final Path repo = Files.createDirectory(root.resolve("remote"));
    run(repo, "init", "-b", "main").require("Initialize");
    Files.writeString(repo.resolve("source.txt"), "Unrelated");
    commit(repo);
    return new GitRemote(repo.toString(), Optional.empty(), Optional.empty());
  }

  private static void commit(Path repo) {
    run(repo, "add", ".").require("Stage fixture");
    run(repo, "-c", "user.name=fixture", "-c", "user.email=test@example.org",
        "commit", "-m", "Fixture").require("Commit");
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }
}
