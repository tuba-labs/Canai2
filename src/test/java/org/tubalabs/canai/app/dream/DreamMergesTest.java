package org.tubalabs.canai.app.dream;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.memories.CategoryConsolidation;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;

class DreamMergesTest extends TicketRepositoryFixture {
  @Test
  void checksInstructionsAndKeepsReferencesThroughAutomaticMerge() throws IOException {
    final MemoryService catalog = MemoryService.products(checkout);
    store.resolveCategoriesWith(catalog);
    final CategoryConsolidation queue = new CategoryConsolidation(store, catalog);
    catalog.createCategory("Filters");
    catalog.createCategory("Filtering");
    catalog.saveCategoryInstructions("Filtering", "Keep selections", "");
    final TicketDbo ticket = store.register(new TicketDraft("Ticket", "Review",
        TicketPriority.MEDIUM, false, ENGINE, ENGINE), List.of("Filtering"), List.of(),
        List.of(), "Tester");
    final String old = catalog.aliases().reference("Filtering");
    final DreamJournal journal = new DreamJournal(checkout.resolve("history"));
    final DreamMerges merges = new DreamMerges(queue, journal);
    final DreamReviewDbo manual = pin(journal, queue);
    merges.submit(manual, false);
    assertThat(queue.pending()).hasSize(1);
    assertThat(catalog.listCategories()).hasSize(2);
    final DreamReviewDbo stale = pin(journal, queue);
    catalog.saveCategoryInstructions("Filters", "Other guidance", "");
    merges.submit(stale, true);
    assertThat(journal.review(stale.run(), stale.id()).state()).isEqualTo(State.STALE);
    merges.submit(pin(journal, queue), true);
    assertThat(queue.pending()).singleElement().matches(review -> review.conflict());
    catalog.saveCategoryInstructions("Filters", "Keep selections",
        catalog.categoryInstructions(List.of("Filters")).getFirst().revision());
    final DreamReviewDbo automatic = pin(journal, queue);
    merges.submit(automatic, true);
    assertThat(journal.review(automatic.run(), automatic.id()).state()).isEqualTo(State.AUTOMATIC);
    assertThat(catalog.listCategories()).containsExactly("Filters");
    assertThat(catalog.aliases().canonical(old)).isEqualTo("Filters");
    assertThat(store.categories().find(ticket.id(), "Filters")).isPresent();
    assertThat(catalog.categoryInstructions(List.of("Filters")).getFirst().markdown())
        .isEqualTo("Keep selections");
  }

  private DreamReviewDbo pin(DreamJournal journal, CategoryConsolidation queue) throws IOException {
    final UUID run = UUID.randomUUID();
    journal.categories(run, queue.scan());
    final DreamFinding finding = new DreamFinding(Action.MERGE, Kind.CATEGORY, Optional.empty(),
        Optional.empty(), "Combine filters", "Filters", "Filtering", "Filters", "Same usage",
        "Same scope");
    final DreamReviewDbo row = new DreamReviewDbo(run, UUID.randomUUID(), finding, State.PENDING,
        Optional.empty(), "", "", "", "");
    journal.record(new DreamRunDbo(run, CLOCK.instant(), "", "", "", "", "", "", "", true),
        List.of(), List.of(row));
    return row;
  }
}
