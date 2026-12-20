package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.report.site.BlogRenderer;
import org.tubalabs.canai.app.settings.BlogSettingsDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.git.PagesBranch;
import org.tubalabs.canai.integration.git.PagesBranch.Target;
import org.tubalabs.canai.integration.github.GitHubAppException;
import org.tubalabs.canai.integration.github.GitHubRepository;
import org.tubalabs.canai.integration.github.WebsiteRepository;

@Component
@RequiredArgsConstructor
final class GitHubPagesPublisher implements ReportPublisher {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final PagesBranch branch;
  private final BlogRenderer renderer;
  private final WebsiteRepository website;

  @Override
  public void initialize(BoardBaseDbo board, boolean hasPosts) throws IOException {
    if (settings.blog(board).integrated()) {
      branch.initialize(site(board, Target.INTEGRATED), boards.publicationRemote(board),
          renderer.empty(), hasPosts);
    }
  }

  @Override
  public void requestBuild(BoardBaseDbo board) throws IOException {
    final BlogSettingsDbo blog = settings.blog(board);
    if (!blog.integrated() || !blog.publish()) {
      return;
    }
    final Path site = site(board, Target.INTEGRATED);
    final Optional<String> pending = branch.pendingBuild(site);
    if (pending.isPresent()) {
      try {
        if (!branch.updateHomepage(site, boards.publicationRemote(board), pending.get())) {
          website.requestBuild(GitHubRepository.fromCloneUrl(board.gitPath()).orElseThrow(),
              pending.get());
        }
      } catch (final GitHubAppException failure) {
        throw new WebsiteBuildException(failure);
      }
      branch.requested(site, pending.get());
    }
  }

  @Override
  public URI publish(BoardBaseDbo board, ReportSnapshot snapshot) throws IOException {
    final TicketId ticket = snapshot.article().ticket();
    final BlogSettingsDbo blog = settings.blog(board);
    final URI article = BlogLocation.url(blog, ticket);
    final Map<String, byte[]> files = renderer.render(snapshot);
    final Target target = target(blog);
    branch.publish(site(board, target), boards.publicationRemote(board), target,
        message(ticket, snapshot.revision(), snapshot.videos()), files);
    return article;
  }

  @Override
  public Optional<URI> recover(BoardBaseDbo board, TicketId ticket, int revision,
      Optional<UUID> videos) throws IOException {
    final BlogSettingsDbo blog = settings.blog(board);
    final URI article = BlogLocation.url(blog, ticket);
    final Target target = target(blog);
    return branch.published(site(board, target), boards.publicationRemote(board), target,
        message(ticket, revision, videos))
        ? Optional.of(article) : Optional.empty();
  }

  private static Target target(BlogSettingsDbo blog) {
    return blog.integrated() ? Target.INTEGRATED : Target.STANDALONE;
  }

  private Path site(BoardBaseDbo board, Target target) throws IOException {
    final BoardSettingsDbo current = settings.boardOverrides(board);
    if (!current.publishBlog()
        || current.testingBranch().filter(target::reserved).isPresent()
        || current.deploymentBranch().filter(target::reserved).isPresent()) {
      throw new IOException("Check development blog and branch settings.");
    }
    return BlogLocation.site(boards.boardCheckoutDirectory(board), board);
  }

  private static String message(TicketId ticket, int revision, Optional<UUID> videos) {
    return "Publish " + ticket + " update " + revision
        + videos.map(id -> " videos " + id).orElse("");
  }
}
