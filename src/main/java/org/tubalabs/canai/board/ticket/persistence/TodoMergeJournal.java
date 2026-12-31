package org.tubalabs.canai.board.ticket.persistence;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;

/** One local intent per board, under the exclusive index lock. */
record TodoMergeJournal(TicketBoard board) {
  private Path file() {
    return board.files().local().resolve("todo-merge.yml");
  }

  void prepare(TodoMergeDbo plan) throws IOException {
    board.files().createDirectories(file().getParent());
    board.files().writeText(file(), new String(TicketYaml.bytes(plan), UTF_8));
  }

  Optional<TodoMergeDbo> pending() throws IOException {
    if (!board.files().regular(file())) {
      return Optional.empty();
    }
    final TodoMergeDbo plan = TicketYaml.read(board.files(), file(), TodoMergeDbo.class);
    final TicketId id = plan.replacement();
    if (board.writes().unfinished(id)) {
      throw new IOException("Recover the interrupted registration for " + id + " first.");
    }
    if (board.locations.find(id).isEmpty()) {
      // Registration never published. None of the other appends can have started.
      if (board.locations.occupied(id)) {
        throw new IOException("Refresh the board to locate " + id + ".");
      }
      complete();
      return Optional.empty();
    }
    return Optional.of(plan);
  }

  void complete() throws IOException {
    Files.delete(file());
    board.unfinishedMerge = Set.of();
  }

  void isolate() throws IOException {
    if (board.files().regular(file())) {
      board.unfinishedMerge = TicketYaml.read(board.files(), file(), TodoMergeDbo.class).affected();
      board.problems.invalid(file(), "Interrupted To do merge. Recover any interrupted ticket "
          + "writes and reopen the board to finish.", null);
    }
  }
}
