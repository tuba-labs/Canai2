package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.knowledge.audit.AuditDecision;
import org.tubalabs.canai.board.knowledge.audit.AuditEntry;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding.Action;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;

class AuditCatalogTest extends TicketRepositoryFixture {
  private static final List<String> CATEGORIES = List.of("UI");
  private static final AuditDecision REMOVE = new AuditDecision(Action.DELETE,
      Optional.empty(), "", "", "", true);
  private MemoryService products;
  private LessonService lessons;
  private AuditCatalog catalog;
  private MemoryDbo source;
  private AuditEntry original;

  @BeforeEach
  void prepare() throws IOException {
    products = MemoryService.products(checkout);
    lessons = new LessonService(checkout, products);
    catalog = new AuditCatalog(products, lessons, store, MemoryDbo.DEFAULT_MAX_FACT_CHARACTERS);
    source = products.createProduct("Original", CATEGORIES, "Original text");
    original = AuditEntry.entries(products.current().snapshot()).get(source.entryId());
  }

  @Test
  void protectsExistingLinksAndPendingProposals() throws IOException {
    final TicketId ticket = create().id();
    for (final String key : List.of(source.memoryId(), source.entryId().toString())) {
      store.memories().connect(ticket, key, "Tester");
      assertThatThrownBy(() -> catalog.apply(original, REMOVE))
          .isInstanceOf(MemoryReviewConflict.class).hasMessageContaining("linked");
      store.memories().disconnect(ticket, key);
    }
    final MemorySuggestionService suggestions = products.suggestions(checkout);
    final UUID review = suggestions.submit(new MemoryProposal.Update(source.memoryId(),
        List.of(), List.of(), "New text"), Optional.empty());
    assertThatThrownBy(() -> catalog.apply(original, REMOVE))
        .isInstanceOf(MemoryReviewConflict.class).hasMessageContaining("pending");
    assertThat(products.find(source.entryId())).contains(source);
    suggestions.reject(review);
    catalog.apply(original, REMOVE);
    assertThat(MemoryService.products(checkout).find(source.entryId())).isEmpty();
  }

  @Test
  void waitsForAnOngoingTicketEditAndHonorsItsNewLink() throws IOException {
    final TicketId ticket = create().id();
    final FutureTask<Void> deletion = new FutureTask<>(() -> {
      catalog.apply(original, REMOVE);
      return null;
    });
    store.readConsistently(ticket, () -> {
      final Thread worker = Thread.startVirtualThread(deletion);
      await().until(() -> worker.getState() == Thread.State.TIMED_WAITING || deletion.isDone());
      assertThat(deletion.isDone()).isFalse();
      store.memories().connect(ticket, source.entryId().toString(), "Tester");
      return true;
    });
    assertThatThrownBy(() -> deletion.get(5, TimeUnit.SECONDS))
        .hasCauseInstanceOf(MemoryReviewConflict.class).hasMessageContaining("linked");
    assertThat(products.find(source.entryId())).contains(source);
  }

  @Test
  void comparesBothSidesAgainstDiskBeforeWritingAnything() throws IOException {
    final MemoryDbo target = products.createProduct("Target", CATEGORIES, "Destination");
    final MemoryService external = MemoryService.products(checkout);
    external.saveReviewed(target.toBuilder().memory("New evidence").build(), target.revision());
    final AuditDecision merge = new AuditDecision(Action.MERGE, Optional.of(target.entryId()),
        target.revision(), "Revised", "Combined", true);
    assertThatThrownBy(() -> catalog.apply(original, merge))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThat(products.find(source.entryId())).contains(source);
    assertThat(products.find(target.entryId()).orElseThrow().memory()).isEqualTo("New evidence");
    external.saveReviewed(source.toBuilder().memory("Someone edited this").build(),
        source.revision());
    assertThatThrownBy(() -> catalog.apply(original, REMOVE))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThat(products.find(source.entryId()).orElseThrow().memory())
        .isEqualTo("Someone edited this");
  }

  @Test
  void preservesLessonIdentityAndOriginAcrossAnExplicitCrossCatalogMerge() throws IOException {
    final KnowledgeOrigin origin = new KnowledgeOrigin(create().id(), UUID.randomUUID(),
        "a".repeat(40));
    final LessonDbo lesson = lessons.create("Test this", "Exercise the form", CATEGORIES,
        Optional.of(origin));
    catalog.apply(original, new AuditDecision(Action.MERGE, Optional.of(lesson.entryId()),
        lesson.revision().toString(), "Combined", "Test the form with saved text.", true));
    final MemoryService reopened = MemoryService.products(checkout);
    final LessonDbo merged = new LessonService(checkout, reopened).find(lesson.entryId())
        .orElseThrow();
    assertThat(reopened.find(source.entryId())).isEmpty();
    assertThat(merged.origin()).isEqualTo(origin);
    assertThat(merged.revision()).isNotEqualTo(lesson.revision());
    assertThat(merged.content()).isEqualTo("Test the form with saved text.");
    assertThat(merged.categories()).isEqualTo(CATEGORIES);
  }

  @Test
  void rejectsInvalidChoicesBeforeRetiringASource() {
    assertThatThrownBy(() -> new AuditDecision(Action.DELETE, Optional.empty(),
        "", "", "", false)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuditDecision(Action.REWRITE, Optional.empty(),
        "", "Title", " ", false)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> catalog.apply(original, new AuditDecision(Action.MERGE,
        Optional.of(source.entryId()), source.revision(), "Same", "Same", true)))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThat(products.find(source.entryId())).contains(source);
  }
}
