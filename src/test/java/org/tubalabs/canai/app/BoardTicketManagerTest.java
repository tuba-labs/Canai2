package org.tubalabs.canai.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

class BoardTicketManagerTest {
  @TempDir
  Path home;

  @Test
  void scopesRepositoriesLocksAndProblemsToTheirRegisteredSourceCheckout() throws IOException {
    final BoardBaseStore boards = new BoardBaseStore(new CanaiRuntimeDirectory(home.toString(), ""),
        new YamlConfiguration().yamlMapper());
    final BoardBaseDbo one = board(boards, "one");
    final BoardBaseDbo two = board(boards, "two");
    final TicketId id = new TicketId("CA-261128-ABC234");
    final BoardTicketManager manager = new BoardTicketManager(boards,
        new BoardMemoryManager(boards),
        instant -> id);
    final TicketGitRepoStorage first = manager.forBoard(one);
    assertThat(manager.forBoard(one)).isSameAs(first);
    final TicketDbo original = first.tickets().createTicket("First", "", TicketPriority.LOW);
    final TicketDbo independent = manager.forBoard(two).tickets()
        .createTicket("Second", "", TicketPriority.MEDIUM);
    first.memories().connect(id, "deleted.md", "System");
    assertThat(first.tickets().find(id)).contains(original);
    assertThat(manager.forBoard(two).tickets().find(id)).contains(independent);
    assertThat(manager.problems()).singleElement().satisfies(problem -> {
      assertThat(problem.problemId()).startsWith("one/");
      assertThat(problem.name()).contains("deleted.md");
    });
    final Path catalog = Files.createDirectories(boards.checkoutDirectory(one)
        .resolve(".canai/memories"));
    Files.writeString(catalog.resolve("deleted.md"), "Build\nRestored from Git");
    manager.refresh(one);
    assertThat(manager.problems()).isEmpty();
  }

  private static BoardBaseDbo board(BoardBaseStore boards, String id) throws IOException {
    final BoardBaseDbo board = BoardBaseDbo.builder().id(id).name(id).gitPath("fixture")
        .localFolder("boards/" + id + "/source").build();
    try (final BoardBaseStore.Staging staging = boards.stage(board)) {
      Files.createDirectory(staging.checkout());
      boards.publish(staging, board);
    }
    return board;
  }
}
