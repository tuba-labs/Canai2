package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.ticket.TicketId;

class LessonServiceTest {
  @Test
  void sharesNormalizedCategoriesAndRetainsLessonProvenance(@TempDir Path root) throws IOException {
    final MemoryService catalog = MemoryService.products(root);
    catalog.createCategory("Empty");
    catalog.createProduct("Policy", List.of("Build"), "Approved");
    final LessonService service = new LessonService(root, catalog);
    final KnowledgeOrigin origin = new KnowledgeOrigin(new TicketId("CA-261218-CX74H6"),
        UUID.randomUUID(), "a".repeat(40));
    final LessonDbo entry = service.create("Summary", "Body", List.of(" build "),
        Optional.of(origin));
    assertThat(catalog.listCategories()).containsExactly("Build", "Empty");
    assertThat(service.byCategory("BUILD")).containsExactly(entry);
    final LessonDbo changed = service.update(entry.entryId(), "Updated", "New", List.of("Tests"));
    final LessonService reopened = new LessonService(root, catalog);
    assertThat(reopened.find(entry.entryId())).contains(changed);
    assertThat(changed.origin()).isEqualTo(origin);
    assertThat(changed.revision()).isNotEqualTo(entry.revision());
    final LessonDbo unrelated = reopened.create("Other", "Advice", List.of("Build"),
        Optional.empty());
    reopened.delete(entry.entryId());
    assertThat(reopened.list()).containsExactly(unrelated);
    assertThat(catalog.getMemories()).extracting(MemoryDbo::memory).containsExactly("Approved");
    assertThat(catalog.listCategories()).containsExactly("Build", "Empty");
  }

  @Test
  void checksTheSavedRevisionEvenWhileTheDisplayIsCached(@TempDir Path root) throws IOException {
    final LessonService service = new LessonService(root, MemoryService.products(root));
    final LessonDbo original = service.create("Before", "Body", List.of("Build"), Optional.empty());
    final LessonService other = new LessonService(root, MemoryService.products(root));
    final LessonDbo updated = other.update(original.entryId(), "After", "Body", List.of("Build"));
    assertThat(service.display()).containsExactly(original);
    assertThat(service.find(original.entryId())).contains(updated);
    assertThat(service.display()).containsExactly(updated);
  }

  @Test
  void refusesEmptyAndMultipleCategoriesOnCreateAndEdit(@TempDir Path root) throws IOException {
    final LessonService service = new LessonService(root, MemoryService.products(root));
    final LessonDbo saved = service.create("Tip", "Body", List.of("Build"), Optional.empty());
    for (final List<String> invalid : List.of(List.<String>of(), List.of("UI", "Build"),
        List.of("UI, Build"), List.of(" "))) {
      assertThatThrownBy(() -> service.create("Tip", "Body", invalid, Optional.empty()))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> service.update(saved.entryId(), "Tip", "Edit", invalid))
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThat(service.list()).containsExactly(saved);
  }
}
