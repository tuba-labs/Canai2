package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RepositoryMemorySuggestionServiceTest {
  @TempDir
  Path boardDirectory;

  @Test
  void reloadsPendingProposalsAndPersistsDecisions() throws IOException {
    final Path checkout = Files.createDirectory(boardDirectory.resolve("checkout"));
    final MemoryService approved = MemoryService.open(checkout);
    final MemorySuggestionService pending = MemorySuggestionService.open(boardDirectory, approved);
    final MemoryDbo accepted = new MemoryDbo("build.md", true, List.of("Build"), "Run tests.",
        "Run tests.");
    final MemoryDbo rejected = accepted.toBuilder().memoryId("other.md").build();
    pending.saveMemory(accepted);
    pending.saveMemory(rejected);
    assertThat(approved.getMemories()).isEmpty();

    final MemorySuggestionService reloaded = MemorySuggestionService.open(boardDirectory, approved);
    assertThat(reloaded.get()).containsExactlyInAnyOrder(accepted, rejected);
    reloaded.acceptMemory(accepted);
    reloaded.rejectMemory(rejected);
    assertThat(MemoryService.open(checkout).getMemories()).containsExactly(accepted);
    assertThat(MemorySuggestionService.open(boardDirectory, approved).get()).isEmpty();
  }

  @Test
  void keepsThePendingProposalIfTheDecisionIsStaleOrTheApprovedWriteFails() throws IOException {
    final Path checkout = Files.createDirectory(boardDirectory.resolve("checkout"));
    final MemoryService approved = MemoryService.open(checkout);
    final MemorySuggestionService pending = MemorySuggestionService.open(boardDirectory, approved);
    final MemoryDbo proposal = new MemoryDbo("build.md", true, List.of("Build"), "Run tests.",
        "Run tests.");
    pending.saveMemory(proposal.toBuilder().memory("Run targeted tests.").build());
    assertThatThrownBy(() -> pending.rejectMemory(proposal))
        .isInstanceOf(IllegalStateException.class);
    final MemoryDbo current = pending.get().iterator().next();

    final Path conflict = Files.createDirectories(checkout.resolve(".canai/memories/build.md"));
    assertThatThrownBy(() -> pending.acceptMemory(current))
        .isInstanceOf(UncheckedIOException.class);
    assertThat(pending.get()).containsExactly(current);
    assertThat(approved.getMemories()).isEmpty();

    Files.delete(conflict);
    pending.acceptMemory(current);
    assertThat(pending.get()).isEmpty();
    assertThat(approved.getMemories()).containsExactly(current);
  }
}
