package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BlogSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.github.GitHubRepository;

public final class BlogLocation {
  private BlogLocation() {
  }

  public static Path directory(Path checkout, BoardBaseDbo board) {
    final UUID repository = UUID.nameUUIDFromBytes(
        board.gitPath().getBytes(StandardCharsets.UTF_8));
    return checkout.resolveSibling(".blog-" + repository);
  }

  /** Source publishing retains the original directory, including its Git and build refs. */
  public static Path destination(Path root, Optional<String> separate) {
    return separate.map(url -> {
      final String key = root.getFileName() + "/" + url.toLowerCase(Locale.ROOT);
      return root.resolveSibling(".blog-" + UUID.nameUUIDFromBytes(
          key.getBytes(StandardCharsets.UTF_8)));
    }).orElse(root);
  }

  public static Path site(Path checkout, BoardBaseDbo board) {
    return directory(checkout, board).resolve("site");
  }

  public static URI url(BlogSettingsDbo settings, TicketId ticket) {
    return base(settings).resolve(folder(ticket, settings.integrated()) + ticket + ".html");
  }

  public static URI videoArticle(Path checkout, BoardBaseDbo board, BlogSettingsDbo settings,
      TicketId ticket) throws IOException {
    final ReportJournal journal = new ReportJournal(checkout, board);
    return journal.publication(ticket).map(post -> base(settings).resolve(post.path()))
        .orElseGet(() -> url(settings, ticket));
  }

  // The ticket month is known even when a video is queued before the first article push.
  static String folder(TicketId ticket, boolean monthly) {
    final String id = ticket.value();
    return monthly ? "20" + id.substring(3, 5) + "/" + id.substring(5, 7) + "/" : "";
  }

  public static URI base(BlogSettingsDbo settings) {
    if (settings.publicUrl().isPresent()) {
      return URI.create(settings.publicUrl().get());
    }
    final GitHubRepository repo = GitHubRepository.fromCloneUrl(settings.destination())
        .orElseThrow();
    final String host = repo.owner().toLowerCase(Locale.ROOT) + ".github.io";
    final String path = host.equalsIgnoreCase(repo.name()) ? "" : repo.name() + "/";
    return URI.create("https://" + host + "/" + path + (settings.integrated() ? "devblog/" : ""));
  }
}
