package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.categories.CategoryReview;
import org.tubalabs.canai.board.memories.CategoryConsolidation;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;

class CategoryCardTest extends TicketRepositoryFixture {
  @Test
  void updatesCardsOnAliasChangeAndKeepsPinnedDisplaysStable() throws IOException {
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
    assertThat(cards.active(store).getFirst().categories())
        .extracting(TicketMemoryCategoryDbo::categoryId).containsExactly("prompts");
    assertThat(cards.active(pinned).getFirst().categories()).hasSize(2);
  }
}
