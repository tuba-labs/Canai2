package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;

class EntryRemovalTest extends TicketRepositoryFixture {
  @Test
  void rechecksDiskAndPreservesTheNewVersionAndItsProposals() throws IOException {
    final MemoryService catalog = MemoryService.products(checkout);
    final MemoryDbo saved = catalog.createProduct("Filters", List.of("Board"), "Save filters.");
    final EntryRemoval removal = new EntryRemoval(store, catalog);
    final MemoryService external = MemoryService.products(checkout);
    final MemoryDbo changed = saved.toBuilder().forceFact(true).build();
    external.saveReviewed(changed, saved.revision());

    assertThatThrownBy(() -> removal.deleteProduct(saved.entryId(), saved.revision()))
        .isInstanceOf(MemoryReviewConflict.class).hasMessageContaining("changed");
    assertThat(catalog.find(saved.entryId())).contains(changed);
    external.suggestions(checkout).submit(new MemoryProposal.Update(saved.memoryId(),
        List.of(), List.of(), "Keep filters across sessions."), Optional.empty());
    assertThatThrownBy(() -> removal.deleteProduct(changed.entryId(), changed.revision()))
        .isInstanceOf(MemoryReviewConflict.class).hasMessageContaining("pending");
    final MemoryService reopened = MemoryService.products(checkout);
    assertThat(reopened.find(saved.entryId())).contains(changed);
    assertThat(reopened.suggestions(checkout).pending()).hasSize(1);
  }

  @Test
  void refusesToBreakLegacyTicketLinks() throws IOException {
    final MemoryService catalog = MemoryService.products(checkout);
    final MemoryDbo saved = catalog.createProduct("Filters", List.of("Board"), "Save filters.");
    final TicketId ticket = create().id();
    store.memories().connect(ticket, saved.memoryId(), "Tester");
    final EntryRemoval removal = new EntryRemoval(store, catalog);
    assertThatThrownBy(() -> removal.deleteProduct(saved.entryId(), saved.revision()))
        .isInstanceOf(MemoryReviewConflict.class).hasMessageContaining("linked");
    assertThat(catalog.find(saved.entryId())).contains(saved);
    assertThat(store.memories().list(ticket)).hasSize(1);
  }
}
