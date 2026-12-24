package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.registration.InMemoryBoards;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.CardColor;
import org.tubalabs.canai.board.categories.CategoryReview;
import org.tubalabs.canai.board.memories.CategoryConsolidation;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;

class CategoryCardTest extends TicketRepositoryFixture {
  @Test
  void automaticColorSkipsUncoloredLinksAndBreaksTimestampTiesByName() throws IOException {
    try (final FileSystem files = InMemoryBoards.boardFiles()) {
      checkout = Files.createDirectory(files.getPath("/board"));
      open();
      checkTiedColors();
    }
  }

  private void checkTiedColors() {
    final TicketDraft draft = new TicketDraft("Colors", "", TicketPriority.HIGH, false,
        ENGINE, ENGINE);
    store.register(draft, List.of("Analysis", "Testing", "design"), List.of(), List.of(),
        "Editor");
    final BoardCardCache cards = new BoardCardCache(mock(ModelPricingService.class));
    final BoardCard card = cards.active(store).getFirst();
    final Map<String, CardColor> colors = Map.of(
        "DESIGN", CardColor.BLUE, "TESTING", CardColor.PINK);
    assertThat(card.categories()).extracting(TicketMemoryCategoryDbo::categoryId)
        .containsExactlyInAnyOrder("Analysis", "Testing", "design");
    assertThat(card.color(colors)).contains(CardColor.BLUE);
    final TicketMemoryCategoryDbo testing = card.categories().stream()
        .filter(link -> link.categoryId().equals("Testing")).findFirst().orElseThrow();
    final TicketMemoryCategoryDbo design = card.categories().stream()
        .filter(link -> link.categoryId().equals("design")).findFirst().orElseThrow();
    assertThat(design.timestamp()).isEqualTo(testing.timestamp());
  }

  @Test
  void updatesCardsOnCategoryMergeAndKeepsPinnedDisplaysStable() throws IOException {
    final MemoryService catalog = MemoryService.products(checkout);
    store.resolveCategoriesWith(catalog);
    catalog.createCategory("prompt");
    catalog.createCategory("prompts");
    final TicketId id = create().id();
    store.categories().add(id, "prompt", "Editor");
    store.categories().add(id, "prompts", "Editor");
    final BoardCardCache cards = new BoardCardCache(mock(ModelPricingService.class));
    final TicketGitRepoStorage pinned = store.display();
    assertThat(cards.active(pinned).getFirst().categories()).hasSize(2);
    final CategoryConsolidation queue = new CategoryConsolidation(store, catalog);
    final CategoryReview item = queue.scan().propose("prompts", "prompt", "Same scope");
    queue.suggest(List.of(item));
    queue.approve(item.proposal().id(), "prompts", "");
    assertThat(store.activeRevisions()).isEqualTo(pinned.activeRevisions());
    assertThat(store.categories().aliases()).isNotEqualTo(pinned.categories().aliases());
    assertThat(cards.active(store).getFirst().categories())
        .extracting(TicketMemoryCategoryDbo::categoryId).containsExactly("prompts");
    assertThat(cards.active(pinned).getFirst().categories()).hasSize(2);
    catalog.saveCategoryColor("prompts", Optional.of(CardColor.BLUE),
        Optional.empty());
    final UUID primary = catalog.aliases().primary("prompts").orElseThrow();
    for (final String name : List.of("Guidance", "GUIDANCE")) {
      catalog.renameCategory(primary, catalog.aliases().canonical(primary.toString()), name);
      final BoardCard current = cards.active(store).getFirst();
      assertThat(current.categories()).extracting(TicketMemoryCategoryDbo::categoryId)
          .containsExactly(name);
      assertThat(current.color(catalog.categoryColors())).contains(CardColor.BLUE);
    }
  }
}
