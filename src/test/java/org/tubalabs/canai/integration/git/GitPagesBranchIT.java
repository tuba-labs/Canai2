package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.report.BlogLocation;
import org.tubalabs.canai.integration.git.PagesBranch.Target;

@Tag("manual-integration")
class GitPagesBranchIT {
  @Test
  void switchingSitesKeepsOldBuildAndGitHistoryIsolated(@TempDir Path root) throws IOException {
    final Path application = Files.createDirectory(root.resolve("application"));
    final Path website = Files.createDirectory(root.resolve("website"));
    run(application, "init", "--bare", "-b", "main").require("Initialize");
    run(website, "init", "--bare", "-b", "main").require("Initialize");
    final GitRemote source = new GitRemote(application.toString(), Optional.empty(),
        Optional.empty());
    final GitRemote separate = new GitRemote(website.toString(), Optional.empty(),
        Optional.empty());
    final Path journal = root.resolve(".blog-original");
    final Path first = BlogLocation.destination(journal, Optional.empty()).resolve("site");
    final String url = "https://github.com/Web/News.git";
    final Path second = BlogLocation.destination(journal, Optional.of(url)).resolve("site");
    final Map<String, byte[]> empty = Map.of("index.html", new byte[0]);
    final PagesBranch pages = new GitPagesBranch();
    pages.initialize(first, source, empty, false);
    final String article = "CA-261219-3NYFXR.html";
    pages.publish(first, source, Target.INTEGRATED, "Old", Map.of(article, new byte[0]));
    final String before = run(application, "show-ref").require("Source refs");
    assertThat(pages.pendingBuild(first)).isPresent();

    final PagesBranch restarted = new GitPagesBranch();
    restarted.initialize(second, separate, empty, false);
    restarted.publish(second, separate, Target.INTEGRATED, "Fresh",
        Map.of("CA-261220-ABCD23.html", new byte[0]));
    restarted.requested(second, restarted.pendingBuild(second).orElseThrow());
    assertThat(restarted.pendingBuild(second)).isEmpty();
    assertThat(restarted.pendingBuild(first)).isPresent();
    assertThat(run(application, "show-ref").require("Source refs")).isEqualTo(before);
    assertThat(run(website, "ls-tree", "-r", "--name-only", "canai-blog").output().lines())
        .containsExactly("CA-261220-ABCD23.html", "index.html");
    assertThat(run(website, "log", "--format=%s", "canai-blog").output().lines())
        .containsExactly("Fresh", "Initialize integrated development log");
  }

  @Test
  void initializesOnceAndRecoversAfterLostAcknowledgements(@TempDir Path root) throws IOException {
    final Path repository = Files.createDirectory(root.resolve("remote"));
    run(repository, "init", "--bare", "-b", "main").require("Initialize");
    final GitRemote remote =
        new GitRemote(repository.toString(), Optional.empty(), Optional.empty());
    final PagesBranch pages = new GitPagesBranch();
    final Path site = Files.createDirectory(root.resolve("site"));
    final Map<String, byte[]> empty =
        Map.of("index.html", "Empty".getBytes(StandardCharsets.UTF_8));
    pages.initialize(site, remote, empty, false);
    final String first = pages.pendingBuild(site).orElseThrow();
    run(site, "update-ref", "-d", Target.INTEGRATED.ref).require("Lose local confirmation");
    pages.initialize(site, remote, empty, false);
    pages.requested(site, first);
    pages.initialize(site, remote, empty, false);
    assertThat(pages.pendingBuild(site)).isEmpty();
    assertThat(run(repository, "branch", "--list").output()).isEqualTo("canai-blog");
    assertThatThrownBy(() -> pages.initialize(root.resolve("other"), remote, empty, false))
        .isInstanceOf(GitCheckoutException.class);
    pages.publish(site, remote, Target.INTEGRATED, "New post", empty);
    assertThat(pages.pendingBuild(site).orElseThrow()).isNotEqualTo(first);
    assertThat(run(repository, "rev-list", "--count", "canai-blog").output()).isEqualTo("2");
  }

  @Test
  void publishesOnlyExplicitAssetsAndNeverOverwritesOtherBranches(@TempDir Path root)
      throws IOException {
    final Path repository = Files.createDirectory(root.resolve("source"));
    run(repository, "init", "-b", "main").require("Initialize");
    Files.writeString(repository.resolve("private.txt"), "unrelated");
    run(repository, "add", "private.txt").require("Stage");
    run(repository, "-c", "user.name=fixture", "-c", "user.email=test@example.org",
        "commit", "-m", "Source").require("Commit");
    final String initial = run(repository, "rev-parse", "HEAD").require("Head");
    final List<String> branches = List.of("test", "deploy", "canai-board", "canai/implementation");
    for (final String name : branches) {
      run(repository, "branch", name).require("Create fixture");
    }
    final GitRemote remote =
        new GitRemote(repository.toString(), Optional.empty(), Optional.empty());
    final PagesBranch pages = new GitPagesBranch();
    final Path site = root.resolve("site");
    final String finding = "dream-9de2c643-4ed2-421c-8ad2-cf742dc26c41.html";
    final String article = "CA-261219-3NYFXR.html";
    final byte[] first = "First".getBytes(StandardCharsets.UTF_8);
    pages.publish(site, remote, Target.STANDALONE, "Initial",
        Map.of("index.html", first, article, first, finding, first));
    assertThat(pages.published(site, remote, Target.STANDALONE, "Initial")).isTrue();
    Files.writeString(site.resolve("unrelated.txt"), "private");
    final byte[] updated = "Updated".getBytes(StandardCharsets.UTF_8);
    pages.publish(site, remote, Target.STANDALONE, "Updated",
        Map.of(article, updated, finding, updated));
    assertThat(pages.published(site, remote, Target.STANDALONE, "Initial")).isFalse();
    assertThat(pages.published(site, remote, Target.STANDALONE, "Updated")).isTrue();
    assertThat(run(repository, "ls-tree", "-r", "--name-only", "gh-pages").output().lines())
        .containsExactly(article, finding, "index.html");
    assertThat(run(repository, "show", "gh-pages:" + article).output()).isEqualTo("Updated");
    assertThat(run(repository, "show", "gh-pages:" + finding).output()).isEqualTo("First");
    assertThat(run(repository, "rev-list", "--count", "gh-pages").output()).isEqualTo("2");
    assertThatThrownBy(() -> pages.publish(root.resolve("other"), remote, Target.STANDALONE,
        "Unsafe", Map.of("index.html", first))).isInstanceOf(GitCheckoutException.class);
    assertThatThrownBy(() -> pages.publish(site, remote, Target.STANDALONE, "Unsafe",
        Map.of("../private.txt", first))).isInstanceOf(IOException.class);
    pages.initialize(site, remote, Map.of(), true);
    assertThat(run(repository, "show", "canai-blog:" + article).output()).isEqualTo("Updated");
    final String monthly = "2026/12/CA-261220-ABCD23.html";
    pages.publish(site, remote, Target.INTEGRATED, "Next",
        Map.of(monthly, first, "articles.json", first, finding, updated));
    assertThat(run(repository, "show", "canai-blog:" + finding).output()).isEqualTo("First");
    assertThat(run(repository, "show", "canai-blog:" + monthly).output()).isEqualTo("First");
    assertThat(run(repository, "show", "canai-blog:" + article).output()).isEqualTo("Updated");
    assertThat(run(repository, "cat-file", "-e", "gh-pages:" + monthly).ok()).isFalse();
    assertThatThrownBy(() -> pages.publish(site, remote, Target.INTEGRATED, "Unsafe",
        Map.of("2026/../" + article, first))).isInstanceOf(IOException.class);
    assertThat(run(repository, "show", "gh-pages:" + article).output()).isEqualTo("Updated");
    for (final String branch : branches) {
      assertThat(run(repository, "rev-parse", branch).output()).isEqualTo(initial);
    }
    assertThat(run(repository, "rev-parse", "HEAD").output()).isEqualTo(initial);
    assertThat(run(repository, "status", "--porcelain").output()).isEmpty();
  }
}
