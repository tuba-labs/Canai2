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
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.git.PagesBranch;

@Component
@RequiredArgsConstructor
final class GitHubPagesPublisher implements ReportPublisher {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final PagesBranch branch;
  private final BlogRenderer renderer;

  @Override
  public URI publish(BoardBaseDbo board, ReportSnapshot snapshot) throws IOException {
    final TicketId ticket = snapshot.article().ticket();
    final URI article = BlogLocation.url(board, ticket);
    final Map<String, byte[]> files = renderer.render(snapshot);
    final Path site = site(board);
    branch.publish(site, boards.publicationRemote(board),
        message(ticket, snapshot.revision(), snapshot.videos()), files);
    return article;
  }

  @Override
  public Optional<URI> recover(BoardBaseDbo board, TicketId ticket, int revision,
      Optional<UUID> videos) throws IOException {
    final URI article = BlogLocation.url(board, ticket);
    return branch.published(site(board), boards.publicationRemote(board),
        message(ticket, revision, videos))
        ? Optional.of(article) : Optional.empty();
  }

  private Path site(BoardBaseDbo board) throws IOException {
    final BoardSettingsDbo current = settings.boardOverrides(board);
    if (!current.publishBlog()
        || current.testingBranch().filter(PagesBranch.NAME::equalsIgnoreCase).isPresent()
        || current.deploymentBranch().filter(PagesBranch.NAME::equalsIgnoreCase).isPresent()) {
      throw new IOException("Check development blog and branch settings.");
    }
    return ReportJournal.directory(boards.boardCheckoutDirectory(board), board).resolve("site");
  }

  private static String message(TicketId ticket, int revision, Optional<UUID> videos) {
    return "Publish " + ticket + " update " + revision
        + videos.map(id -> " videos " + id).orElse("");
  }
}
