package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.knowledge.KnowledgeBatch;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.knowledge.KnowledgeConflict;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.ticket.TicketId;

class KnowledgeCatalogTest {
  @TempDir
  Path checkout;

  @Test
  void editsPublishedLessonsIndependentlyOfTheProductQueue() throws IOException {
    final MemoryService catalog = MemoryService.products(checkout);
    final LessonService lessons = new LessonService(checkout, catalog);
    final MemorySuggestionFiles files = new MemorySuggestionFiles(checkout);
    final KnowledgeFiles published = files.knowledge();
    final KnowledgeOrigin origin = new KnowledgeOrigin(new TicketId("CA-261218-ABC234"),
        UUID.randomUUID(), "a".repeat(40));
    final KnowledgePublicationDbo batch = new KnowledgePublicationDbo(origin, 1, "b".repeat(40), 1);
    final LessonDbo lesson = new LessonDbo(UUID.randomUUID(), "Check timing", "Delay the response.",
        List.of("Timing"), origin);
    final MemorySuggestionDbo suggestion = new MemorySuggestionDbo(UUID.randomUUID(), 1,
        Optional.of(origin.ticketId()), new MemoryProposal.Create("filters.md", List.of("UI"),
        "Preserve selections."), Optional.empty(), Optional.empty(), Optional.of(origin),
        Optional.of("Refresh behaviour"), UUID.randomUUID());
    published.save(lesson);
    files.save(suggestion);
    published.prepare(batch);
    final MemorySuggestionService reviews = MemorySuggestionService.open(checkout, catalog);
    assertThat(reviews.queue().size()).isZero();
    assertThat(lessons.list()).isEmpty();
    published.publish(batch);
    // This fixture writes the marker outside the catalog, just like an incoming checkout.
    catalog.refresh();
    assertThat(reviews.queue().size()).isOne();
    assertThat(lessons.list()).containsExactly(lesson);
    assertThat(catalog.listCategories()).containsExactly("Timing");
    reviews.accept(suggestion.id(), "", new MemoryReview.Edit(MemoryReview.Mode.NEW,
        "Preserve this selection.", false));
    final MemoryDbo accepted = catalog.find(suggestion.entryId()).orElseThrow();
    assertThat(accepted.memorySummary()).isEqualTo("Refresh behaviour");
    final List<MemorySuggestionDbo> history = reviews.history();
    lessons.update(lesson.entryId(), "Clock", "Set a fixed clock.", List.of("Testing"));
    assertThat(new LessonService(checkout, catalog).find(lesson.entryId()).orElseThrow().origin())
        .isEqualTo(origin);
    assertThat(catalog.listCategories()).containsExactly("Testing", "UI");
    lessons.delete(lesson.entryId());
    assertThat(lessons.list()).isEmpty();
    assertThat(catalog.listCategories()).containsExactly("UI");
    assertThat(reviews.counts().get(origin.ticketId()))
        .isEqualTo(new MemorySuggestionService.Counts(1, 1));
    assertThat(reviews.history()).isEqualTo(history);
    assertThat(catalog.find(suggestion.entryId())).contains(accepted);
  }

  @Test
  void interruptedDecisionStaysPendingUntilItsSavedResultIsConfirmed() throws IOException {
    final MemoryService catalog = MemoryService.products(checkout);
    final MemorySuggestionService reviews = MemorySuggestionService.open(checkout, catalog);
    final UUID id = reviews.submit(new MemoryProposal.Create("test.md", List.of("QA"), "Advice"),
        Optional.empty());
    final MemoryReview.Edit edit = new MemoryReview.Edit(MemoryReview.Mode.NEW, "Approved", false);
    reviews.accept(id, "", edit);
    final MemorySuggestionDbo accepted = reviews.history().getFirst();
    // Simulate a restart after the product was saved but before the decision was recorded.
    final MemorySuggestionDbo interrupted = accepted.toBuilder().decision(Optional.empty()).build();
    new MemorySuggestionFiles(checkout).save(interrupted);
    final MemoryService restarted = MemoryService.products(checkout);
    final MemorySuggestionService pending = MemorySuggestionService.open(checkout, restarted);
    assertThat(pending.queue().size()).isOne();
    assertThat(restarted.current().snapshot().products()).isEmpty();
    assertThat(restarted.listCategories()).isEmpty();
    assertThatThrownBy(() -> pending.reject(id)).isInstanceOf(MemoryReviewConflict.class);
    pending.accept(id, "", new MemoryReview.Edit(MemoryReview.Mode.NEW, "Ignored", false));
    assertThat(restarted.current().snapshot().products().values()).extracting(MemoryDbo::memory)
        .containsExactly("Approved");
    assertThat(pending.queue().size()).isZero();
  }

  @Test
  void legacyAssignmentsStayOutOfNewPromptsAndCannotBeRepublished() throws IOException {
    final Path folder = Files.createDirectories(checkout.resolve(".canai/memories"));
    Files.writeString(folder.resolve("legacy.md"), "UI, Timing\nLegacy rule.");
    final MemoryService catalog = MemoryService.products(checkout);
    final KnowledgeOrigin origin = new KnowledgeOrigin(new TicketId("CA-261218-ABC234"),
        UUID.randomUUID(), "a".repeat(40));
    final LessonDbo lesson = new LessonDbo(UUID.randomUUID(), "Clock", "Control time.",
        List.of("Timing"), origin);
    final LessonDbo legacy = new LessonDbo(UUID.randomUUID(), "Old", "Advice", List.of(), origin);
    final KnowledgeSnapshot snapshot = KnowledgeSnapshot.of(catalog, List.of(legacy, lesson));
    assertThat(snapshot.products()).isEmpty();
    assertThat(snapshot.lessons()).containsOnlyKeys(lesson.entryId());
    assertThat(catalog.find("legacy.md")).isPresent();

    final KnowledgeChange create = new KnowledgeChange.Create("New", "Rule", List.of("UI"));
    for (final KnowledgeChange invalid : List.of(
        new KnowledgeChange.Create("Old", "Body", List.of("UI", "Timing")),
        new KnowledgeChange.Update(lesson.entryId(), "New", "Body", null, List.of("UI"), List.of()),
        new KnowledgeChange.Update(lesson.entryId(), "New", "Body", null, List.of(),
            List.of("Timing")))) {
      final KnowledgeBatch batch = new KnowledgeBatch(origin.ticketId(), origin.exchange(),
          snapshot.revisions(), List.of(create), List.of(invalid), List.of());
      assertThatThrownBy(() -> batch.resolve(snapshot)).isInstanceOf(KnowledgeConflict.class);
    }
  }

  @Test
  void legacyBookmarksSurviveStorageRenamesAndSummaryChanges() throws IOException {
    final Path folder = Files.createDirectories(checkout.resolve(".canai/memories"));
    final Path before = Files.writeString(folder.resolve("legacy.md"), "Board\nOriginal.");
    final MemoryService catalog = MemoryService.products(checkout);
    final MemoryDbo entry = catalog.find("legacy.md").orElseThrow();
    Files.move(before, folder.resolve("renamed.md"));
    catalog.refresh();
    catalog.saveReviewed(entry.toBuilder().memorySummary("Summary only").build(), entry.revision());
    catalog.refresh();
    final MemoryDbo edited = catalog.find(entry.entryId()).orElseThrow();
    assertThat(edited.memorySummary()).isEqualTo("Summary only");
    assertThat(edited.revision()).isNotEqualTo(entry.revision());
    assertThat(catalog.find("legacy.md")).contains(edited);
    assertThat(before).doesNotExist();
  }
}
