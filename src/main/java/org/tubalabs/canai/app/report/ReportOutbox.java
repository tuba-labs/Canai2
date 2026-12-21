package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.report.ReportPublished.Type;
import org.tubalabs.canai.app.report.video.PublicationVideo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.notification.BlogPost;

/** Drain in publication order even if an earlier listener failed or the process stopped. */
@Component
@RequiredArgsConstructor
public final class ReportOutbox {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;

  public void drain(String board, Sink sink) throws IOException {
    drain(boards.find(board).orElseThrow(), sink);
  }

  public synchronized void drain(BoardBaseDbo board, Sink sink) throws IOException {
    final Path root = ReportJournal.directory(boards.sourceCheckoutDirectory(board), board);
    if (Files.notExists(root.resolve("announcements"))) {
      return;
    }
    final Path checkout = boards.boardCheckoutDirectory(board);
    final ReportJournal journal = new ReportJournal(checkout, board);
    final Set<TicketId> waiting = new HashSet<>();
    for (final ReportPublished event : journal.pending()) {
      if (!event.board().equals(board.id())) {
        throw new IOException("Unexpected board in announcement.");
      }
      if (waiting.contains(event.ticket())) {
        continue;
      }
      final Optional<ReportPublished> ready = announcement(board, checkout, journal, event);
      if (ready.isEmpty()) {
        // Keep this ticket's later revisions behind its first message across replay.
        waiting.add(event.ticket());
        continue;
      }
      sink.accept(ready.orElseThrow());
      journal.acknowledge(event);
    }
  }

  private Optional<ReportPublished> announcement(BoardBaseDbo board, Path checkout,
      ReportJournal journal, ReportPublished event) throws IOException {
    if (event.type() != Type.PUBLISHED || event.post().isEmpty()
        || event.post().orElseThrow().video().isPresent()) {
      return Optional.of(event);
    }
    final Path revision = journal.entries(event.ticket()).get(event.revision() - 1);
    final ReportEntryDbo entry = journal.entry(event.ticket(), revision);
    final PublicationVideo video = PublicationVideo.read(checkout, board, event.ticket(),
        event.iteration(), entry.exchange());
    if (video.pending() && settings.boardOverrides(board).publishBlog()) {
      return Optional.empty();
    }
    if (video.url().isEmpty()) {
      return Optional.of(event);
    }
    final BlogPost post = event.post().orElseThrow().toBuilder().video(video.url()).build();
    return Optional.of(event.toBuilder().post(Optional.of(post)).build());
  }

  public synchronized void drainDreams(BoardBaseDbo board, DreamSink sink) throws IOException {
    final Path root = BlogLocation.directory(boards.sourceCheckoutDirectory(board), board);
    if (Files.exists(root.resolve("dream-announcements"))) {
      new DreamOutbox(root).drain(board.id(), sink);
    }
  }

  public interface DreamSink {
    void accept(DreamPublished event) throws IOException;
  }

  public interface Sink {
    void accept(ReportPublished event) throws IOException;
  }
}
