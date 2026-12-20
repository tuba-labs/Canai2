package org.tubalabs.canai.app.report;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;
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

  public static Path site(Path checkout, BoardBaseDbo board) {
    return directory(checkout, board).resolve("site");
  }

  public static URI url(BlogSettingsDbo settings, TicketId ticket) {
    return base(settings).resolve(ticket + ".html");
  }

  public static URI base(BlogSettingsDbo settings) {
    if (settings.publicUrl().isPresent()) {
      return URI.create(settings.publicUrl().get());
    }
    final GitHubRepository repo = GitHubRepository.fromCloneUrl(settings.repository())
        .orElseThrow();
    final String host = repo.owner().toLowerCase(Locale.ROOT) + ".github.io";
    final String path = host.equalsIgnoreCase(repo.name()) ? "" : repo.name() + "/";
    return URI.create("https://" + host + "/" + path + (settings.integrated() ? "devblog/" : ""));
  }
}
