package org.tubalabs.canai.app.board.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.registrations;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.board.registration.BoardRegistrationFixture;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryProposal;
import org.tubalabs.canai.board.memories.MemoryReview;
import org.tubalabs.canai.board.memories.MemorySuggestionService;

class BoardMemoryManagerTest {
  @TempDir
  Path directory;

  @Test
  void preloadsRegisteredCheckoutsAndKeepsTheirCachesIndependent() throws IOException {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(directory.toString(), "");
    final BoardBaseService boards = registrations(runtime);
    final BoardBaseDbo first = register(boards, "first", "At startup.");
    final BoardBaseDbo second = register(boards, "second", "A different board.");

    try (final AnnotationConfigApplicationContext context =
             new AnnotationConfigApplicationContext()) {
      context.registerBean(BoardBaseService.class, () -> boards);
      context.register(BoardMemoryManager.class);
      context.refresh();
      final BoardMemoryManager manager = context.getBean(BoardMemoryManager.class);
      assertThat(boards.checkoutDirectory(first).resolveSibling(".knowledge-migrated"))
          .doesNotExist();
      context.publishEvent(new OwnershipAcquired(true));

      Files.delete(boards.checkoutDirectory(first).resolve(".canai/memories/setup.md"));

      assertThat(manager.forBoard(first).getMemories()).containsExactly(
          new MemoryDbo("setup.md", true, List.of("Setup"), "At startup.", "At startup."));
      assertThat(manager.forBoard(second).getMemories()).containsExactly(
          new MemoryDbo("setup.md", true, List.of("Setup"), "A different board.",
              "A different board."));
      final BoardBaseDbo added = register(boards, "added", "Added while running.");
      assertThat(manager.forBoard(added).listCategories()).containsExactly("Setup");

      final MemorySuggestionService suggestions = manager.suggestionsForBoard(first);
      final MemoryDbo proposal = new MemoryDbo("build.md", true, List.of("Build"), "Run tests.",
          "Run tests.");
      final UUID id = suggestions.submit(new MemoryProposal.Create(proposal.memoryId(),
          proposal.category(), proposal.memory()), Optional.empty());
      assertThat(manager.suggestionsForBoard(first)).isSameAs(suggestions);
      assertThat(manager.suggestionsForBoard(second).queue().next()).isEmpty();
      assertThat(manager.forBoard(first).getMemories()).doesNotContain(proposal);
      suggestions.accept(id, "", new MemoryReview.Edit(MemoryReview.Mode.NEW,
          proposal.memory(), false));
      assertThat(manager.forBoard(first).getMemories()).contains(proposal);
      assertThat(manager.forBoard(second).getMemories()).doesNotContain(proposal);
      Files.writeString(boards.boardCheckoutDirectory(first).resolve(".canai/memories/setup.md"),
          "Setup\nUpdated during warm-up.");
      context.publishEvent(new OwnershipAcquired(false));
      assertThat(manager.suggestionsForBoard(first)).isNotSameAs(suggestions);
      assertThat(manager.forBoard(first).find("setup.md").orElseThrow().memory())
          .isEqualTo("Updated during warm-up.");
    }
  }

  @Test
  void preservesProductIdentityAfterSummaryAndStorageChanges() throws IOException {
    final BoardBaseService boards =
        registrations(new CanaiRuntimeDirectory(directory.toString(), ""));
    final BoardBaseDbo board = register(boards, "policy", "Legacy agreement");
    final BoardMemoryManager manager = new BoardMemoryManager(boards);
    final MemoryDbo original = manager.forBoard(board).find("setup.md").orElseThrow();
    manager.forBoard(board).rename(original.entryId(), "Approved policy");
    final Path catalog = boards.boardCheckoutDirectory(board).resolve(".canai/memories");
    Files.move(catalog.resolve("setup.md"), catalog.resolve("another.md"));
    final BoardMemoryManager restarted = new BoardMemoryManager(boards);
    final MemoryDbo product = restarted.forBoard(board).find(original.entryId()).orElseThrow();
    assertThat(product.memorySummary()).isEqualTo("Approved policy");
    assertThat(restarted.forBoard(board).find("setup.md")).contains(product);
    assertThat(boards.checkoutDirectory(board).resolve(".canai/memories/setup.md"))
        .hasContent("Setup\nLegacy agreement");
  }

  private static BoardBaseDbo register(BoardBaseService boards, String id, String memory)
      throws IOException {
    final BoardBaseDbo board = BoardRegistrationFixture.register(boards, id, "source");
    final Path memories = Files.createDirectories(boards.checkoutDirectory(board)
        .resolve(".canai/memories"));
    Files.writeString(memories.resolve("setup.md"), "Setup\n" + memory);
    return board;
  }
}
