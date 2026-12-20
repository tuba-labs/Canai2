package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;

/** Drain in publication order even if an earlier listener failed or the process stopped. */
@Component
@RequiredArgsConstructor
public final class ReportOutbox {
  private final BoardBaseService boards;

  public synchronized void acknowledge(ReportPublished event) throws IOException {
    final BoardBaseDbo board = boards.find(event.board()).orElseThrow();
    new ReportJournal(boards.boardCheckoutDirectory(board), board).acknowledge(event);
  }

  public synchronized void drain(BoardBaseDbo board, Sink sink) throws IOException {
    final Path root = ReportJournal.directory(boards.sourceCheckoutDirectory(board), board);
    if (Files.notExists(root.resolve("announcements"))) {
      return;
    }
    final ReportJournal journal = new ReportJournal(boards.boardCheckoutDirectory(board), board);
    for (final ReportPublished event : journal.pending()) {
      if (!event.board().equals(board.id())) {
        throw new IOException("Unexpected board in announcement.");
      }
      sink.accept(event);
      journal.acknowledge(event);
    }
  }

  public interface Sink {
    void accept(ReportPublished event) throws IOException;
  }
}
