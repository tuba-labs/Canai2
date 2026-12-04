package org.tubalabs.canai.app;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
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
    final YAMLMapper yaml = new YamlConfiguration().yamlMapper();
    final BoardBaseStore boards = new BoardBaseStore(runtime, yaml);
    final BoardBaseDbo first = register(boards, "first", "At startup.");
    final BoardBaseDbo second = register(boards, "second", "A different board.");

    try (final AnnotationConfigApplicationContext context =
             new AnnotationConfigApplicationContext()) {
      context.registerBean(BoardBaseStore.class, () -> boards);
      context.register(BoardMemoryManager.class);
      context.refresh();
      final BoardMemoryManager manager = context.getBean(BoardMemoryManager.class);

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
    }
  }

  private static BoardBaseDbo register(BoardBaseStore boards, String id, String memory)
      throws IOException {
    final BoardBaseDbo board = BoardBaseDbo.builder().id(id).name(id)
        .gitPath("https://example.test/board.git").localFolder("boards/" + id + "/source").build();
    try (final BoardBaseStore.Staging staging = boards.stage(board)) {
      final Path memories = Files.createDirectories(staging.checkout().resolve(".canai/memories"));
      Files.writeString(memories.resolve("setup.md"), "Setup\n" + memory);
      boards.publish(staging, board);
    }
    return board;
  }
}
