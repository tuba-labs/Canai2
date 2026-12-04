package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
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
    final MemoryProposal.Create first = new MemoryProposal.Create("build.md", List.of("Build"),
        "Run tests.");
    final MemoryProposal.Create second = new MemoryProposal.Create("build.md", List.of("Git"),
        "Inspect the diff.");
    final UUID accepted = pending.submit(first, Optional.empty());
    final UUID rejected = pending.submit(second, Optional.empty());
    assertThat(approved.getMemories()).isEmpty();

    final MemorySuggestionService reloaded = MemorySuggestionService.open(boardDirectory, approved);
    assertThat(reloaded.queue().size()).isEqualTo(2);
    assertThat(reloaded.queue().next().orElseThrow().suggestion().id()).isEqualTo(accepted);
    assertThatThrownBy(() -> reloaded.reject(rejected)).isInstanceOf(MemoryReviewConflict.class);
    reloaded.accept(accepted, "", new MemoryReview.Edit(MemoryReview.Mode.NEW, first.content(),
        false));
    assertThat(reloaded.queue().next().orElseThrow().suggestion().id()).isEqualTo(rejected);
    reloaded.reject(rejected);
    assertThat(MemoryService.open(checkout).getMemories()).containsExactly(
        MemoryDbo.draft("build.md", List.of("Build"), "Run tests."));
    assertThat(MemorySuggestionService.open(boardDirectory, approved).queue().next()).isEmpty();
  }

  @Test
  void keepsThePendingProposalIfTheDecisionIsStaleOrTheApprovedWriteFails() throws IOException {
    final Path checkout = Files.createDirectory(boardDirectory.resolve("checkout"));
    final MemoryService approved = MemoryService.open(checkout);
    final MemorySuggestionService pending = MemorySuggestionService.open(boardDirectory, approved);
    final MemoryProposal.Create proposal = new MemoryProposal.Create("build.md", List.of("Build"),
        "Run targeted tests.");
    final UUID id = pending.submit(proposal, Optional.empty());
    final MemoryReview.Edit accept = new MemoryReview.Edit(MemoryReview.Mode.NEW,
        proposal.content(), false);
    assertThatThrownBy(() -> pending.accept(id, "old", accept))
        .isInstanceOf(MemoryReviewConflict.class);

    final Path conflict = Files.createDirectories(checkout.resolve(".canai/memories/build.md"));
    assertThatThrownBy(() -> pending.accept(id, "", accept))
        .isInstanceOf(UncheckedIOException.class);
    assertThat(pending.queue().next().orElseThrow().suggestion().publication()).isPresent();
    assertThat(approved.getMemories()).isEmpty();

    Files.delete(conflict);
    final MemorySuggestionService restarted = MemorySuggestionService.open(boardDirectory, approved);
    restarted.accept(id, "", new MemoryReview.Edit(MemoryReview.Mode.NEW, "Other text.", false));
    assertThat(restarted.queue().next()).isEmpty();
    assertThat(approved.getMemories()).containsExactly(
        MemoryDbo.draft("build.md", List.of("Build"), "Run targeted tests."));
  }

  @Test
  void replacesLegacyProposalTextWithoutInferringCategoryRemovals() throws IOException {
    final Path checkout = Files.createDirectory(boardDirectory.resolve("checkout"));
    final Path legacy = Files.createDirectories(boardDirectory.resolve(".canai/memory-suggestions"))
        .resolve("build.md");
    Files.writeString(legacy, "X\nProposed memory.");
    final MemoryService approved = MemoryService.open(checkout);
    approved.saveMemory(MemoryDbo.draft("build.md", List.of("X", "Y", "Z"), "Saved memory."));
    final MemorySuggestionService pending = MemorySuggestionService.open(boardDirectory, approved);
    final MemoryReview review = pending.queue().next().orElseThrow();
    assertThat(review.categoryMismatch()).isTrue();
    assertThat(legacy).doesNotExist();

    pending.accept(review.suggestion().id(), review.revision(),
        new MemoryReview.Edit(MemoryReview.Mode.REPLACE, "", true));
    assertThat(approved.find("build.md")).contains(
        MemoryDbo.draft("build.md", List.of("X", "Y", "Z"), "Proposed memory."));
  }

  @Test
  void changesCategoriesOnlyWhenTheReviewerApprovesTheRequestedDelta() throws IOException {
    final Path checkout = Files.createDirectory(boardDirectory.resolve("checkout"));
    final MemoryService approved = MemoryService.open(checkout);
    approved.saveMemory(MemoryDbo.draft("build.md", List.of("X", "Y", "Z"), "Saved memory."));
    final MemorySuggestionService pending = MemorySuggestionService.open(boardDirectory, approved);
    final MemoryProposal.Update proposal = new MemoryProposal.Update("build.md", List.of("A"),
        List.of("Y"), "Suggested text.");
    final UUID append = pending.submit(proposal, Optional.empty());
    final UUID merge = pending.submit(proposal, Optional.empty());
    final MemoryReview first = pending.queue().next().orElseThrow();
    pending.accept(append, first.revision(), new MemoryReview.Edit(MemoryReview.Mode.APPEND, "",
        false));
    assertThat(approved.find("build.md")).contains(MemoryDbo.draft("build.md",
        List.of("X", "Y", "Z"), "Saved memory.\n\nSuggested text."));
    final MemoryReview second = pending.queue().next().orElseThrow();
    pending.accept(merge, second.revision(),
        new MemoryReview.Edit(MemoryReview.Mode.MERGE, "Merged text.", true));
    assertThat(approved.find("build.md")).contains(
        MemoryDbo.draft("build.md", List.of("X", "Z", "A"), "Merged text."));
  }
}
