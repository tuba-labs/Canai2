package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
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
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.report.BlogLocation;
import org.tubalabs.canai.app.report.site.BlogRenderer;
import org.tubalabs.canai.app.report.site.Homepage;
import org.tubalabs.canai.app.settings.BlogSettingsDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.git.PagesBranch.Target;

@Tag("manual-integration")
class HomepageBuildIT {
  @Test
  void buildsProjectAndBlogSeparatelyWithoutPublishingCheckoutFiles(@TempDir Path root)
      throws IOException {
    final Path repository = Files.createDirectory(root.resolve("remote"));
    run(repository, "init", "--bare", "-b", "main").require("Initialize");
    final GitRemote remote =
        new GitRemote(repository.toString(), Optional.empty(), Optional.empty());
    final BoardBaseDbo board = new BoardBaseDbo("team", "Summit",
        "https://github.com/team/Summit.git", null);
    final BoardBaseService boards = mock(BoardBaseService.class);
    final BoardSettingsManager settings = mock(BoardSettingsManager.class);
    final Path checkout = Files.createDirectory(root.resolve("checkout"));
    when(boards.boardCheckoutDirectory(board)).thenReturn(checkout);
    when(boards.publicationRemote(board)).thenReturn(remote);
    when(settings.blog(board)).thenReturn(new BlogSettingsDbo(board.gitPath(), true, false, true,
        Optional.empty()));
    final PagesBranch pages = new GitPagesBranch();
    final Homepage homepage = new Homepage(settings, boards, pages);
    final Path site = BlogLocation.site(checkout, board);
    pages.initialize(site, remote, new BlogRenderer().empty(), false);
    Files.writeString(site.resolve("private.txt"), "Private");
    assertThat(homepage.create(board)).isTrue();
    assertThat(run(repository, "show", "gh-pages:devblog/index.html").output())
        .contains("No updates yet", "../");

    final Path owner = root.resolve("owner");
    run(root, "clone", "-b", "gh-pages", repository.toString(), owner.toString()).require("Clone");
    final Path home = owner.resolve("index.html");
    final String custom = Files.readString(home).replace("Project overview", "About Summit");
    Files.writeString(home, custom);
    Files.writeString(owner.resolve("trail-guide.html"), custom);
    run(owner, "add", ".").require("Stage");
    run(owner, "-c", "user.name=fixture", "-c", "user.email=test@example.org",
        "commit", "-m", "Customize").require("Commit");
    run(owner, "push", "origin", "gh-pages").require("Publish edits");

    final String article = "CA-261220-BP3FP4.html";
    pages.publish(site, remote, Target.INTEGRATED, "Post",
        Map.of(article, "<nav></nav><p>New post</p>".getBytes(StandardCharsets.UTF_8)));
    assertThat(pages.updateHomepage(site, remote, pages.pendingBuild(site).orElseThrow())).isTrue();
    assertThat(homepage.create(board)).isFalse();
    assertThat(run(repository, "show", "gh-pages:index.html").output())
        .contains("About Summit", "Trail guide", "devblog/");
    assertThat(run(repository, "show", "gh-pages:devblog/" + article).output())
        .contains("../trail-guide.html", "New post");
    assertThat(run(repository, "ls-tree", "-r", "--name-only", "gh-pages").output())
        .doesNotContain("private.txt", "build.mjs", ".github");
    assertThat(run(repository, "branch", "--list", "main").output()).isEmpty();
  }
}
