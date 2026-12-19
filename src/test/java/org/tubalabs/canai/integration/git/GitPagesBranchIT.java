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

@Tag("manual-integration")
class GitPagesBranchIT {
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
    final String article = "CA-261219-3NYFXR.html";
    final byte[] first = "First".getBytes(StandardCharsets.UTF_8);
    pages.publish(site, remote, "Initial", Map.of("index.html", first, article, first));
    assertThat(pages.published(site, remote, "Initial")).isTrue();
    Files.writeString(site.resolve("unrelated.txt"), "private");
    pages.publish(site, remote, "Updated",
        Map.of(article, "Updated".getBytes(StandardCharsets.UTF_8)));
    assertThat(pages.published(site, remote, "Initial")).isFalse();
    assertThat(pages.published(site, remote, "Updated")).isTrue();
    assertThat(run(repository, "ls-tree", "-r", "--name-only", "gh-pages").output().lines())
        .containsExactly(article, "index.html");
    assertThat(run(repository, "show", "gh-pages:" + article).output()).isEqualTo("Updated");
    assertThat(run(repository, "rev-list", "--count", "gh-pages").output()).isEqualTo("2");
    assertThatThrownBy(() -> pages.publish(root.resolve("other"), remote, "Unsafe",
        Map.of("index.html", first))).isInstanceOf(GitCheckoutException.class);
    assertThatThrownBy(() -> pages.publish(site, remote, "Unsafe", Map.of("../private.txt", first)))
        .isInstanceOf(IOException.class);
    for (final String branch : branches) {
      assertThat(run(repository, "rev-parse", branch).output()).isEqualTo(initial);
    }
    assertThat(run(repository, "rev-parse", "HEAD").output()).isEqualTo(initial);
    assertThat(run(repository, "status", "--porcelain").output()).isEmpty();
  }
}
