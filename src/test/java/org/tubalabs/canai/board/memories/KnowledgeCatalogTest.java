package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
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
    assertThat(reviews.queue().size()).isOne();
    assertThat(lessons.list()).containsExactly(lesson);
    assertThat(catalog.listCategories()).containsExactly("Timing");
    reviews.accept(suggestion.id(), "", new MemoryReview.Edit(MemoryReview.Mode.NEW,
        "Preserve this selection.", false));
    final MemoryDbo accepted = catalog.find(suggestion.entryId()).orElseThrow();
    assertThat(accepted.memorySummary()).isEqualTo("Refresh behaviour");
    final List<MemorySuggestionDbo> history = reviews.history();
    lessons.update(lesson.entryId(), "Clock", "Set a fixed clock.", List.of("Testing", "ui"));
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
