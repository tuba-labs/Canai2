package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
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
import org.tubalabs.canai.integration.git.GitRemote;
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
    final BlogSettingsDbo blog = settings.blog(board);
    if (blog.integrated()) {
      branch.initialize(site(board, blog), remote(board, blog),
          renderer.empty(), hasPosts);
    }
  }

  @Override
  public boolean requestBuild(BoardBaseDbo board) throws IOException {
    final BlogSettingsDbo blog = settings.blog(board);
    if (!blog.integrated() || !blog.publish()) {
      return false;
    }
    final Path site = site(board, blog);
    final Optional<String> pending = branch.pendingBuild(site);
    if (pending.isPresent()) {
      try {
        website.requestBuild(repository(blog), pending.get());
      } catch (final GitHubAppException failure) {
        throw new WebsiteBuildException(failure);
      }
      branch.requested(site, pending.get());
    }
    return pending.isPresent();
  }

  @Override
  public URI publish(BoardBaseDbo board, ReportSnapshot snapshot) throws IOException {
    final TicketId ticket = snapshot.article().ticket();
    final BlogSettingsDbo blog = settings.blog(board);
    final URI article = BlogLocation.base(blog).resolve(snapshot.article().path());
    final Map<String, byte[]> files = renderer.render(snapshot, log(board, blog).posts());
    final Target target = target(blog);
    branch.publish(site(board, blog), remote(board, blog), target,
        message(ticket, snapshot.revision(), snapshot.videos()), files);
    return article;
  }

  @Override
  public Optional<URI> recover(BoardBaseDbo board, PublicationDbo attempt) throws IOException {
    final BlogSettingsDbo blog = settings.blog(board);
    final URI article = BlogLocation.base(blog).resolve(attempt.path());
    final Target target = target(blog);
    return branch.published(root(board, blog).resolve("site"), remote(board, blog), target,
        message(attempt.ticket(), attempt.revision(), attempt.videos()))
        ? Optional.of(article) : Optional.empty();
  }

  private DreamLog log(BoardBaseDbo board, BlogSettingsDbo blog) throws IOException {
    return new DreamLog(BlogLocation.directory(boards.boardCheckoutDirectory(board), board),
        true, blog.separateRepository());
  }

  @Override
  public void dreams(BoardBaseDbo board, List<PublicationDbo> catalog) throws IOException {
    final BlogSettingsDbo blog = settings.blog(board);
    final DreamLog log = log(board, blog);
    final Target target = target(blog);
    final Path site = site(board, blog);
    final String pending = target.name() + "-attempt";
    final String published = target.name() + "-published";
    final Optional<UUID> attempted = log.receipt(pending);
    final String prefix = "Publish Dreaming log ";
    if (attempted.isPresent() && !attempted.equals(log.receipt(published))
        && branch.published(site, remote(board, blog), target,
            prefix + attempted.get())) {
      log.record(published, attempted.get());
    }
    initialize(board, !catalog.isEmpty());
    final List<DreamPostDbo> posts = log.posts();
    final UUID revision = UUID.nameUUIDFromBytes(posts.toString().getBytes(StandardCharsets.UTF_8));
    if (log.receipt(published).filter(revision::equals).isEmpty()) {
      final List<ReportSnapshot.Article> articles = catalog.stream().map(ReportAssembler::article)
          .sorted(Comparator.comparing(ReportSnapshot.Article::published).reversed()).toList();
      log.record(pending, revision);
      branch.publish(site, remote(board, blog), target, prefix + revision,
          renderer.index(articles, posts));
      log.record(published, revision);
    }
    // Also reconcile a stop between Git confirmation and writing the announcement.
    final DreamOutbox outbox = new DreamOutbox(
        BlogLocation.directory(boards.boardCheckoutDirectory(board), board));
    for (final DreamPostDbo post : posts) {
      if (post.publicSummary().isPresent()) {
        outbox.record(new DreamPublished(board.id(), post, BlogLocation.base(blog)
            .resolve(post.path())));
      }
    }
  }

  private static Target target(BlogSettingsDbo blog) {
    return blog.integrated() ? Target.INTEGRATED : Target.STANDALONE;
  }

  private static GitHubRepository repository(BlogSettingsDbo blog) {
    return GitHubRepository.fromCloneUrl(blog.destination()).orElseThrow();
  }

  private GitRemote remote(BoardBaseDbo board, BlogSettingsDbo blog) {
    return blog.separateRepository().isPresent()
        ? boards.blogRemote(repository(blog)) : boards.publicationRemote(board);
  }

  private Path root(BoardBaseDbo board, BlogSettingsDbo blog) throws IOException {
    return BlogLocation.destination(BlogLocation.directory(boards.boardCheckoutDirectory(board),
        board), blog.separateRepository());
  }

  private Path site(BoardBaseDbo board, BlogSettingsDbo blog) throws IOException {
    final BoardSettingsDbo current = settings.boardOverrides(board);
    if (!current.publishBlog()
        || blog.separateRepository().isEmpty()
        && current.testingBranch().filter(target(blog)::reserved).isPresent()) {
      throw new IOException("Check development blog and branch settings.");
    }
    return root(board, blog).resolve("site");
  }

  private static String message(TicketId ticket, int revision, Optional<UUID> videos) {
    return "Publish " + ticket + " update " + revision
        + videos.map(id -> " videos " + id).orElse("");
  }
}
