package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.knowledge.attachments.KnowledgeAttachmentDbo;
import org.tubalabs.canai.board.knowledge.attachments.KnowledgeAttachments;
import org.tubalabs.canai.board.memories.SummaryReview.Entry;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;

class SummaryReviewTest {
  @TempDir
  Path board;
  private MemoryService products;
  private LessonService lessons;
  private SummaryReview review;

  @BeforeEach
  void open() throws IOException {
    products = MemoryService.products(board);
    lessons = new LessonService(board, products);
    review = new SummaryReview(products, lessons, 10);
  }

  @Test
  void rechecksTheBoardLimitBeforeReadingOrApplyingASuggestion() {
    final MemoryDbo item = products.createProduct("Old summary", List.of("UI"), "📝".repeat(11));
    final Entry entry = Entry.product(item);
    assertThat(review.entries()).containsExactly(entry);
    final SummaryReview raised = new SummaryReview(products, lessons, 11);
    assertThat(raised.entries()).isEmpty();
    assertThatThrownBy(() -> raised.text(entry)).hasMessageContaining("is a fact");
    assertThatThrownBy(() -> raised.apply(entry, "New")).hasMessageContaining("is a fact");
    assertThat(products.find(item.entryId())).contains(item);
  }

  @Test
  void onlySummariesChangeAndAttachmentsAndOriginSurviveReopening() throws IOException {
    final KnowledgeAttachments files = new KnowledgeAttachments(board);
    final TicketAttachmentUpload upload = new TicketAttachmentUpload("guide.txt", "text/plain",
        () -> new ByteArrayInputStream(new byte[] {65, 66}));
    final MemoryDbo draft = products.createProduct("Long reference", List.of("UI"), "Long body");
    final MemoryDbo product = files.save(Kind.PRODUCT, draft.entryId(),
        "Details ".repeat(40) + KnowledgeAttachments.reference(upload.id()), List.of(upload),
        body -> {
          final MemoryDbo saved = draft.toBuilder().memory(body).isFact(false).build();
          products.saveReviewed(saved, draft.revision());
          return saved;
        });
    final KnowledgeOrigin origin = new KnowledgeOrigin(new TicketId("CA-261218-CX74H6"),
        UUID.randomUUID(), "a".repeat(40));
    final LessonDbo lesson = lessons.create("Long lesson", "Advice", List.of("Build"),
        Optional.of(origin));
    final Entry changed = review.apply(Entry.lesson(lesson), "Tip");
    review.apply(Entry.product(product), "Guide");
    open();
    assertThat(products.find(product.entryId()))
        .contains(product.toBuilder().memorySummary("Guide").build());
    final KnowledgeAttachmentDbo file = files.list(Kind.PRODUCT, product.entryId(),
        product.memory()).getFirst();
    assertThat(files.read(file, 0, 2)).containsExactly(65, 66);
    assertThat(changed.revision()).isNotEqualTo(lesson.revision().toString());
    assertThat(lessons.find(lesson.entryId())).contains(lesson.toBuilder().summary("Tip")
        .revision(UUID.fromString(changed.revision())).build());
  }

  @Test
  void skipsForcedDeletedAndConcurrentlyEditedEntries() throws IOException {
    final MemoryDbo product = products.createProduct("Old summary", List.of("UI"), "Body");
    final LessonDbo lesson = lessons.create("Advice", "Use fixtures", List.of("UI"),
        Optional.empty());
    final MemoryDbo forced = product.toBuilder().forceFact(true).build();
    products.saveReviewed(forced, product.revision());
    assertThat(review.entries()).containsExactly(Entry.lesson(lesson));
    for (final Entry entry : List.of(Entry.product(product), Entry.product(forced))) {
      assertThatThrownBy(() -> review.text(entry)).hasMessageContaining("Force fact");
      assertThatThrownBy(() -> review.apply(entry, "New")).hasMessageContaining("Force fact");
    }
    assertThat(products.find(product.entryId())).contains(forced);
    final LessonService other = new LessonService(board, MemoryService.products(board));
    final LessonDbo updated = other.update(lesson.entryId(), "Newer", "New text", List.of("UI"));
    assertThatThrownBy(() -> review.apply(Entry.lesson(lesson), "Tip"))
        .hasMessageContaining("changed");
    assertThat(lessons.find(lesson.entryId())).contains(updated);
    other.delete(lesson.entryId());
    assertThatThrownBy(() -> review.apply(Entry.lesson(updated), "Tip"))
        .hasMessageContaining("deleted");
    assertThat(lessons.find(lesson.entryId())).isEmpty();
  }

  @Test
  void validatesAcceptedTextAndChecksDiskBeforeReplacingAProduct() throws IOException {
    final MemoryDbo product = products.createProduct("Search", List.of("UI"), "Keep filters");
    final Entry entry = Entry.product(product);
    for (final String invalid : List.of("x\ny", " \t", "Too long", " ")) {
      assertThatThrownBy(() -> review.apply(entry, invalid))
          .isInstanceOf(IllegalArgumentException.class);
    }
    final MemoryService other = MemoryService.products(board);
    other.rename(product.entryId(), "Other");
    assertThatThrownBy(() -> review.apply(entry, "New")).isInstanceOf(MemoryReviewConflict.class);
    assertThat(products.find(product.entryId())).isEqualTo(other.find(product.entryId()));
  }
}
