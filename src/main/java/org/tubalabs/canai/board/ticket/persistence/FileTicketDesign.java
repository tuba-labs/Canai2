package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.design.TicketRunningDesignService;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;

@RequiredArgsConstructor
final class FileTicketDesign implements TicketRunningDesignService {
  private static final String NAME = "design.md";
  private final TicketBoard board;

  @Override
  public Optional<String> getDesignDocument(TicketId ticket) {
    return board.readAt(ticket, directory -> {
      final Path file = directory.resolve(NAME);
      return board.read(file, () -> board.files().regular(file)
          ? Optional.of(board.files().text(file)) : Optional.empty());
    });
  }

  @Override
  public void saveDesign(TicketId ticket, String text) {
    board.at(ticket, directory -> {
      try (final TicketWrite write = board.writes().begin(ticket, directory)) {
        stage(write, text);
        write.update();
      }
      return null;
    });
  }

  static void stage(TicketWrite write, String text) throws IOException {
    write.text(NAME, text);
  }
}
