package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.report.ReportSnapshot.Update;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Local outbox. One writer per ticket under its lock. A rename exposes a complete revision. */
final class ReportJournal {
  private final Path root;
  private final Path destination;
  private final RepositoryFiles files;
  private final ReportGoals goals;
  private final BlogReceipts receipts;

  ReportJournal(Path checkout, BoardBaseDbo board) throws IOException {
    this(checkout, board, Optional.empty());
  }

  ReportJournal(Path checkout, BoardBaseDbo board, Optional<String> separate) throws IOException {
    root = directory(checkout, board);
    destination = BlogLocation.destination(root, separate);
    files = new RepositoryFiles(root.getParent());
    goals = new ReportGoals(files);
    receipts = new BlogReceipts(root, files);
  }

  static Path directory(Path checkout, BoardBaseDbo board) {
    return BlogLocation.directory(checkout, board);
  }

  boolean append(TicketMetadata ticket, UUID exchange, Update update) throws IOException {
    final TicketId id = ticket.id();
    final Path history = root.resolve("history").resolve(id.value());
    final List<Path> entries = files.entries(history);
    if (!entries.isEmpty()) {
      final ReportEntryDbo last = entry(id, entries.getLast());
      if (last.exchange().equals(exchange) && last.title().equals(ticket.title())
          && last.status() == update.status() && last.replacement().equals(update.replacement())
          && goals.read(entries.getLast(), last).equals(update.goals())) {
        return false;
      }
    }
    files.createDirectories(history);
    final int revision = entries.size() + 1;
    final ReportEntryDbo entry = new ReportEntryDbo(id, revision, ticket.responseVersion(),
        exchange, ticket.title(), update.at(), update.status(), update.replacement());
    final Path stage = Files.createTempDirectory(root, ".update-");
    Files.write(stage.resolve("entry.yml"), TicketYaml.bytes(entry));
    goals.write(stage, entry, update.goals());
    TicketFiles.move(stage, history.resolve(String.format(Locale.ROOT, "%010d", revision)));
    return true;
  }

  List<TicketId> tickets() throws IOException {
    return files.entries(root.resolve("history")).stream()
        .map(path -> new TicketId(path.getFileName().toString())).toList();
  }

  List<Path> entries(TicketId ticket) throws IOException {
    return files.entries(root.resolve("history").resolve(ticket.value()));
  }

  ReportEntryDbo entry(TicketId id, Path directory) throws IOException {
    final ReportEntryDbo row = TicketYaml.read(files, directory.resolve("entry.yml"),
        ReportEntryDbo.class);
    if (!id.equals(row.ticket()) || row.revision() != Integer.parseInt(
        directory.getFileName().toString())) {
      throw new IOException("Blog entry identity mismatch.");
    }
    return row;
  }

  Update update(Path directory, ReportEntryDbo row) throws IOException {
    return new Update(row.at(), row.status(), goals.read(directory, row), row.replacement());
  }

  Optional<PublicationDbo> publication(TicketId ticket) throws IOException {
    return receipts.publication(ticket);
  }

  List<PublicationDbo> published() throws IOException {
    final List<PublicationDbo> articles = new ArrayList<>();
    for (final Path path : files.entries(root.resolve("published"))) {
      if (path.getFileName().toString().endsWith(".yml")) {
        articles.add(TicketYaml.read(files, path, PublicationDbo.class));
      }
    }
    return List.copyOf(articles);
  }

  BlogReceipts receipts() {
    return receipts;
  }

  void confirm(PublicationDbo article, ReportPublished event) throws IOException {
    // Stage replay evidence first. Only the published watermark makes it visible.
    files.writeText(announcement(event), new String(TicketYaml.bytes(event),
        StandardCharsets.UTF_8));
    confirm(article);
  }

  void confirm(PublicationDbo article) throws IOException {
    final Path path = root.resolve("published").resolve(article.ticket().value() + ".yml");
    files.writeText(path, new String(TicketYaml.bytes(article), StandardCharsets.UTF_8));
  }

  private Path announcement(ReportPublished event) {
    return root.resolve("announcements").resolve(String.format(Locale.ROOT,
        "%s-%010d.yml", event.ticket(), event.revision()));
  }

  List<ReportPublished> pending() throws IOException {
    final List<ReportPublished> results = new ArrayList<>();
    for (final Path path : files.entries(root.resolve("announcements"))) {
      if (path.getFileName().toString().endsWith(".yml")) {
        final ReportPublished event = TicketYaml.read(files, path, ReportPublished.class);
        final Path watermark = root.resolve("published").resolve(event.ticket() + ".yml");
        if (announcement(event).equals(path) && files.regular(watermark)
            && TicketYaml.read(files, watermark, PublicationDbo.class).revision()
            >= event.revision()) {
          results.add(event);
        }
      }
    }
    return results;
  }

  void acknowledge(ReportPublished event) throws IOException {
    final Path path = announcement(event);
    if (files.regular(path)) {
      Files.deleteIfExists(path);
    }
  }

  Optional<Instant> retryAt() throws IOException {
    final Path path = destination.resolve("retry.yml");
    return files.regular(path)
        ? Optional.of(TicketYaml.read(files, path, PublicationRetryDbo.class).due())
        : Optional.empty();
  }

  void retryAt(Instant due) throws IOException {
    files.writeText(destination.resolve("retry.yml"),
        new String(TicketYaml.bytes(new PublicationRetryDbo(due)), StandardCharsets.UTF_8));
  }

  void clearRetry() throws IOException {
    Files.deleteIfExists(destination.resolve("retry.yml"));
  }

  void attempting(PublicationDbo article) throws IOException {
    files.writeText(destination.resolve("attempt.yml"),
        new String(TicketYaml.bytes(article), StandardCharsets.UTF_8));
  }

  Optional<PublicationDbo> attempt() throws IOException {
    final Path path = destination.resolve("attempt.yml");
    return files.regular(path)
        ? Optional.of(TicketYaml.read(files, path, PublicationDbo.class)) : Optional.empty();
  }

  void clearAttempt() throws IOException {
    Files.deleteIfExists(destination.resolve("attempt.yml"));
  }
}
