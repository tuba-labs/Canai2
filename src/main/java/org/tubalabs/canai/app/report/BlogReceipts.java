package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.integration.notification.BlogPost;
import org.tubalabs.canai.tools.RepositoryFiles;

public final class BlogReceipts {
  private final Path root;
  private final RepositoryFiles files;

  public BlogReceipts(Path checkout, BoardBaseDbo board) throws IOException {
    this(BlogLocation.directory(checkout, board), new RepositoryFiles(checkout.getParent()));
  }

  BlogReceipts(Path root, RepositoryFiles files) {
    this.root = root;
    this.files = files;
  }

  void record(Optional<PublicationDbo> previous, PublicationDbo post, URI article)
      throws IOException {
    if (previous.isPresent()) {
      final PublicationDbo legacy = previous.orElseThrow();
      save(legacy, legacy.published().toInstant(), Optional.empty());
    }
    save(post, Instant.now(), Optional.of(article));
  }

  private void save(PublicationDbo post, Instant at, Optional<URI> article) throws IOException {
    // A video can update an article without advancing the report revision.
    final String key = post.revision() + post.videos().map(id -> "-" + id).orElse("");
    final Path path = directory(post.ticket()).resolve(key + ".yml");
    if (!files.regular(path)) {
      final BlogReceiptDbo receipt = receipt(post, at, article);
      files.writeText(path, new String(TicketYaml.bytes(receipt), StandardCharsets.UTF_8));
    }
  }

  private Path directory(TicketId ticket) {
    return root.resolve("receipts").resolve(ticket.value());
  }

  Optional<PublicationDbo> publication(TicketId ticket) throws IOException {
    final Path path = root.resolve("published").resolve(ticket + ".yml");
    return files.regular(path)
        ? Optional.of(TicketYaml.read(files, path, PublicationDbo.class)) : Optional.empty();
  }

  public List<BlogReceiptDbo> history(TicketId ticket) throws IOException {
    final List<BlogReceiptDbo> rows = new ArrayList<>();
    for (final Path path : files.entries(directory(ticket))) {
      if (path.getFileName().toString().endsWith(".yml")) {
        final BlogReceiptDbo row = TicketYaml.read(files, path, BlogReceiptDbo.class);
        if (!ticket.equals(row.ticket())) {
          throw new IOException("Publication receipt identity mismatch.");
        }
        rows.add(row);
      }
    }
    if (rows.isEmpty()) {
      // Older installations retain only the latest article and its original publication date.
      publication(ticket).filter(p -> ticket.equals(p.ticket()))
          .ifPresent(p -> rows.add(receipt(p, p.published().toInstant(), Optional.empty())));
    }
    return List.copyOf(rows);
  }

  private static BlogReceiptDbo receipt(PublicationDbo post, Instant time, Optional<URI> article) {
    final String body = post.preview().map(preview ->
        preview.post().map(BlogPost::body).orElse(preview.excerpt())).orElse("");
    return new BlogReceiptDbo(post.ticket(), post.revision(), time, post.status(),
        post.title(), body, article);
  }
}
