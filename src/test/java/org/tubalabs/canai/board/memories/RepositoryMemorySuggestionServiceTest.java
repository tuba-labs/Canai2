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
import org.tubalabs.canai.board.knowledge.ProductFinding;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Outcome;
import org.tubalabs.canai.board.memories.MemorySuggestionService.Counts;
import org.tubalabs.canai.board.ticket.TicketId;

class RepositoryMemorySuggestionServiceTest {
  @TempDir
  Path boardDirectory;

  @Test
  void replacingReviewedTextKeepsTheFactOverrideOnDisk() throws IOException {
    final Path checkout = Files.createDirectory(boardDirectory.resolve("checkout"));
    final MemoryService catalog = MemoryService.open(checkout);
    final MemoryDbo forced = MemoryDbo.draft("ui.md", List.of("UI"), "Before")
        .toBuilder().forceFact(true).build();
    catalog.saveMemory(forced);
    final MemorySuggestionService pending = MemorySuggestionService.open(boardDirectory, catalog);
    final String replacement = "After".repeat(50);
    final UUID id = pending.submit(new MemoryProposal.Update("ui.md", List.of(), List.of(),
        replacement), Optional.empty());
    pending.accept(id, forced.revision(), new MemoryReview.Edit(MemoryReview.Mode.REPLACE, "",
        false));
    final MemoryDbo saved = MemoryService.open(checkout).find(forced.entryId()).orElseThrow();
    assertThat(saved.memory()).isEqualTo(replacement);
    assertThat(saved.fitsFact(4)).isTrue();
  }

  @Test
  void discoveryChecksLiveGuidanceAndFollowsTheReviewedCategoryIdentity() throws IOException {
    final MemoryService catalog = MemoryService.products(boardDirectory);
    final MemorySuggestionService queue = catalog.suggestions(boardDirectory);
    final String name = catalog.createCategory("Exports");
    final UUID id = catalog.aliases().primary(name).orElseThrow();
    final ProductScope initial = queue.scope(name, id);
    final ProductFinding rule = new ProductFinding(name, ProductFinding.Kind.PRODUCT,
        "Export scope", "Export includes all matching rows.", "Export every matching page.",
        "Guide", "Exporting the current page alone would omit results.");
    catalog.saveCategoryInstructions(name, "Check filters.", "");
    assertThatThrownBy(() -> queue.propose(initial, List.of(rule)))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThat(queue.queue().size()).isZero();
    final ProductScope updated = queue.scope(name, id);
    assertThat(queue.propose(updated, List.of(rule, rule))).isOne();
    catalog.renameCategory(id, name, "Reports");
    assertThatThrownBy(() -> queue.propose(updated, List.of(rule)))
        .isInstanceOf(MemoryReviewConflict.class);
    final MemoryReview review = queue.queue().next().orElseThrow();
    assertThat(review.categories(false)).containsExactly("Reports");
    assertThat(review.suggestion().evidence().orElseThrow().category()).isEqualTo(name);
    assertThat(catalog.getMemories()).isEmpty();
  }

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
    assertThat(reloaded.reviewCounts().pending()).isEqualTo(2);
    assertThat(reloaded.queue().next().orElseThrow().suggestion().id()).isEqualTo(accepted);
    reloaded.reject(rejected);
    assertThat(reloaded.reviewCounts().pending()).isEqualTo(1);
    assertThat(reloaded.queue().next().orElseThrow().suggestion().id()).isEqualTo(accepted);
    reloaded.accept(accepted, "", new MemoryReview.Edit(MemoryReview.Mode.NEW, first.content(),
        false));
    assertThatThrownBy(() -> reloaded.reject(rejected)).isInstanceOf(MemoryReviewConflict.class);
    assertThat(reloaded.reviewCounts().pending()).isZero();
    assertThat(MemoryService.open(checkout).getMemories()).containsExactly(
        MemoryDbo.draft("build.md", List.of("Build"), "Run tests."));
    assertThat(MemorySuggestionService.open(boardDirectory, approved).queue().next()).isEmpty();
  }

  @Test
  void replayAfterAnInterruptedBatchOrReviewKeepsOneOriginalAndOneDecision() throws IOException {
    final Path checkout = Files.createDirectory(boardDirectory.resolve("checkout"));
    final MemoryService approved = MemoryService.open(checkout);
    final TicketId ticket = new TicketId("CA-261217-ABC234");
    final Optional<TicketId> origin = Optional.of(ticket);
    final Optional<TicketId> other = Optional.of(new TicketId("CA-261217-ABC235"));
    final MemoryProposal first = new MemoryProposal.Create("setup.md", List.of("UI"), "Original.");
    final MemoryProposal second = new MemoryProposal.Create("build.md", List.of("QA"), "Reject.");
    final MemorySuggestionService initial = MemorySuggestionService.open(boardDirectory, approved);
    final UUID accept = initial.submit(first, origin);
    final MemorySuggestionService resumed = MemorySuggestionService.open(boardDirectory, approved);
    final List<UUID> batch = resumed.submitAll(List.of(second, first), origin);
    assertThat(batch.getLast()).isEqualTo(accept);
    final UUID reject = batch.getFirst();
    assertThat(resumed.submit(first, other)).isNotEqualTo(accept);
    assertThat(resumed.pending(ticket)).hasSize(2);
    assertThat(resumed.counts()).containsEntry(ticket, new Counts(0, 2));
    assertThatThrownBy(() -> resumed.reject(reject, other))
        .isInstanceOf(MemoryReviewConflict.class);
    resumed.reject(reject, origin);
    assertThat(resumed.counts()).containsEntry(ticket, new Counts(1, 2));
    assertThat(approved.getMemories()).isEmpty();
    resumed.accept(accept, origin, "", new MemoryReview.Edit(MemoryReview.Mode.NEW,
        "Edited.", false));
    assertThat(approved.find("setup.md").orElseThrow().memory()).isEqualTo("Edited.");
    approved.saveMemory(MemoryDbo.draft("setup.md", List.of("UI"), "Later revision."));

    final MemorySuggestionService replay = MemorySuggestionService.open(boardDirectory, approved);
    assertThat(replay.submit(first, origin)).isEqualTo(accept);
    assertThat(replay.submit(second, origin)).isEqualTo(reject);
    assertThat(replay.pending(ticket)).isEmpty();
    assertThat(replay.counts()).containsEntry(ticket, new Counts(2, 2));
    assertThatThrownBy(() -> replay.reject(accept, origin))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThat(replay.history()).hasSize(2).allSatisfy(item -> {
      assertThat(item.ticket()).isEqualTo(origin);
      assertThat(item.decision().orElseThrow().timestamp()).isNotNull();
      if (item.id().equals(accept)) {
        assertThat(item.proposal()).isEqualTo(first);
        assertThat(item.decision().orElseThrow().outcome()).isEqualTo(Outcome.ACCEPTED);
        assertThat(item.publication().orElseThrow().result().memory()).isEqualTo("Edited.");
      } else {
        assertThat(item.proposal()).isEqualTo(second);
        assertThat(item.decision().orElseThrow().outcome()).isEqualTo(Outcome.REJECTED);
        assertThat(item.publication()).isEmpty();
      }
    });
  }

  @Test
  void lessonAcceptanceRechecksTheProposalAndProductBeforeRecordingADecision() throws IOException {
    final MemoryService catalog = MemoryService.products(boardDirectory);
    final MemorySuggestionService reviews = catalog.suggestions(boardDirectory);
    final MemoryProposal proposal = new MemoryProposal.Create("menu.md", List.of("UI"), "Hint");
    final UUID id = reviews.submit(proposal, Optional.empty());
    final MemoryService other = MemoryService.products(boardDirectory);
    final MemoryDbo product = MemoryDbo.draft("menu.md", List.of("UI"), "New menu");
    other.saveMemory(product);
    final MemoryReview.Edit edit = new MemoryReview.Edit(MemoryReview.Mode.NEW, "Advice", false);
    assertThatThrownBy(() -> reviews.acceptAsLesson(id, Optional.empty(), "", edit))
        .isInstanceOf(MemoryReviewConflict.class);
    final MemoryReview current = reviews.queue().next().orElseThrow();
    assertThat(current.saved()).contains(product);
    assertThat(current.suggestion().publication()).isEmpty();

    other.suggestions(boardDirectory).reject(id);
    final MemoryReview.Edit replace = new MemoryReview.Edit(MemoryReview.Mode.REPLACE, "", false);
    assertThatThrownBy(() -> reviews.acceptAsLesson(id, Optional.empty(), current.revision(),
        replace)).isInstanceOf(MemoryReviewConflict.class);
    assertThat(reviews.queue().next()).isEmpty();
    assertThat(reviews.history().getFirst().asLesson()).isFalse();
    assertThat(new LessonService(boardDirectory, catalog).list()).isEmpty();
  }

  @Test
  void interruptedLessonAcceptanceCannotSwitchDestinationOrOverwriteLaterEdits()
      throws IOException {
    final MemoryService catalog = MemoryService.products(boardDirectory);
    final MemorySuggestionService reviews = catalog.suggestions(boardDirectory);
    final TicketId ticket = new TicketId("CA-261217-ABC234");
    final MemoryProposal proposal = new MemoryProposal.Create("menu.md", List.of("UI"), "Hint");
    final UUID id = reviews.submit(proposal, Optional.of(ticket));
    final MemoryReview.Edit edit = new MemoryReview.Edit(MemoryReview.Mode.NEW, "Advice", false);
    reviews.acceptAsLesson(id, Optional.of(ticket), "", edit);
    final MemorySuggestionDbo accepted = reviews.history().getFirst();
    final UUID lesson = accepted.publication().orElseThrow().result().entryId();
    // Recreate the interval between writing the Lesson and recording the final decision.
    new MemorySuggestionFiles(boardDirectory).save(
        accepted.toBuilder().decision(Optional.empty()).build());
    final MemoryService reopened = MemoryService.products(boardDirectory);
    final MemorySuggestionService pending = reopened.suggestions(boardDirectory);
    final LessonService lessons = new LessonService(boardDirectory, reopened);
    assertThat(pending.pending(ticket).getFirst().suggestion().asLesson()).isTrue();
    assertThatThrownBy(() -> pending.accept(id, "", edit)).isInstanceOf(MemoryReviewConflict.class);
    assertThatThrownBy(() -> pending.reject(id)).isInstanceOf(MemoryReviewConflict.class);
    lessons.update(lesson, "Later", "Later text", List.of("QA"));
    pending.acceptAsLesson(id, Optional.of(ticket), "",
        new MemoryReview.Edit(MemoryReview.Mode.NEW, "Retry", false));
    reopened.refresh();
    assertThat(lessons.list()).singleElement().satisfies(saved -> {
      assertThat(saved.entryId()).isEqualTo(lesson);
      assertThat(saved.content()).isEqualTo("Later text");
    });
    assertThat(pending.history().getFirst().publication()).isEqualTo(accepted.publication());
    assertThat(pending.pending(ticket)).isEmpty();
    assertThat(pending.submit(proposal, Optional.of(ticket))).isEqualTo(id);
    assertThatThrownBy(() -> pending.acceptAsLesson(id, Optional.of(ticket), "", edit))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThat(reopened.getMemories()).isEmpty();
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
    assertThat(pending.history()).isEmpty();
    assertThat(approved.getMemories()).isEmpty();

    Files.delete(conflict);
    final MemorySuggestionService restarted = MemorySuggestionService.open(boardDirectory, approved);
    restarted.accept(id, "", new MemoryReview.Edit(MemoryReview.Mode.NEW, "Other text.", false));
    assertThat(restarted.queue().next()).isEmpty();
    assertThat(restarted.history()).singleElement().satisfies(item ->
        assertThat(item.publication().orElseThrow().result().memory())
            .isEqualTo(proposal.content()));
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
    approved.saveMemory(MemoryDbo.draft("build.md", List.of("Y"), "Saved memory."));
    final MemorySuggestionService pending = MemorySuggestionService.open(boardDirectory, approved);
    final MemoryReview review = pending.queue().next().orElseThrow();
    assertThat(review.categoryMismatch()).isTrue();
    assertThat(legacy).doesNotExist();

    pending.accept(review.suggestion().id(), review.revision(),
        new MemoryReview.Edit(MemoryReview.Mode.REPLACE, "", true));
    assertThat(approved.find("build.md")).contains(
        MemoryDbo.draft("build.md", List.of("Y"), "Proposed memory."));
  }

  @Test
  void changesCategoriesOnlyWhenTheReviewerApprovesTheRequestedDelta() throws IOException {
    final Path checkout = Files.createDirectory(boardDirectory.resolve("checkout"));
    final MemoryService approved = MemoryService.open(checkout);
    approved.saveMemory(MemoryDbo.draft("build.md", List.of("Y"), "Saved memory."));
    final MemorySuggestionService pending = MemorySuggestionService.open(boardDirectory, approved);
    final MemoryProposal.Update proposal = new MemoryProposal.Update("build.md", List.of("A"),
        List.of("Y"), "Suggested text.");
    final UUID append = pending.submit(proposal, Optional.empty());
    final UUID merge = pending.submit(proposal, Optional.empty());
    final MemoryReview first = pending.queue().next().orElseThrow();
    pending.accept(append, first.revision(), new MemoryReview.Edit(MemoryReview.Mode.APPEND, "",
        false));
    assertThat(approved.find("build.md")).contains(MemoryDbo.draft("build.md",
        List.of("Y"), "Saved memory.\n\nSuggested text."));
    final MemoryReview second = pending.queue().next().orElseThrow();
    pending.accept(merge, second.revision(),
        new MemoryReview.Edit(MemoryReview.Mode.MERGE, "Merged text.", true));
    assertThat(approved.find("build.md")).contains(
        MemoryDbo.draft("build.md", List.of("A"), "Merged text."));
  }

  @Test
  void validatesTheWholeQueueSubmissionAndRechecksTheResultAtReview() throws IOException {
    final MemoryService approved = MemoryService.open(boardDirectory);
    final MemoryDbo saved = approved.createProduct("Rules", List.of("UI"), "Before");
    final String key = saved.memoryId();
    final MemorySuggestionService reviews = MemorySuggestionService.open(boardDirectory, approved);
    final MemoryProposal change = new MemoryProposal.Update(key, List.of("QA"), List.of("UI"),
        "After");
    for (final MemoryProposal invalid : List.of(
        new MemoryProposal.Create("empty.md", List.of(), "Empty"),
        new MemoryProposal.Create("both.md", List.of("UI", "QA"), "Both"),
        new MemoryProposal.Update(key, List.of("QA"), List.of(), "Extra"),
        new MemoryProposal.Update(key, List.of(), List.of("UI"), "None"))) {
      assertThatThrownBy(() -> reviews.submitAll(List.of(change, invalid), Optional.empty()))
          .isInstanceOf(IllegalArgumentException.class);
      assertThat(reviews.queue().size()).isZero();
    }
    final UUID id = reviews.submit(change, Optional.empty());
    final MemoryDbo moved = saved.toBuilder().category(List.of("Build")).build();
    approved.saveMemory(moved);
    final MemoryReview.Edit edit = new MemoryReview.Edit(MemoryReview.Mode.REPLACE, "", true);
    assertThatThrownBy(() -> reviews.accept(id, moved.revision(), edit))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(reviews.queue().next().orElseThrow().suggestion().publication()).isEmpty();
    assertThat(approved.find(key)).contains(moved);
  }
}
