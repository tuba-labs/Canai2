package org.tubalabs.canai.board.ticket.evidence;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;

class TicketSearchTest extends TicketRepositoryFixture {
  @Test
  void evenALiveRepositorySearchUsesOnlyThePublishedGeneration() throws IOException {
    final TicketId cold = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.DONE).build()).id();
    final TicketDbo active = create();
    store.categories().add(active.id(), "Search", "Editor");
    open();
    final TicketId recent = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.DONE).build()).id();
    final UUID revision = store.displayRevision();
    Files.move(active(active.id()), checkout.resolve("offline-active"));
    Files.move(archived(recent), checkout.resolve("offline-archive"));
    final TicketSearch search = new TicketSearch(store);
    final TicketFilter filter = new TicketFilter(Optional.of("SECOND LINE"), Optional.empty(),
        Optional.empty());
    final TicketSearch.Page page = search.search(filter, Optional.empty(), 10);
    assertThat(page.partial()).isTrue();
    assertThat(page.unavailable()).isZero();
    assertThat(page.tickets()).extracting(TicketSummary::id)
        .containsExactlyInAnyOrder(active.id(), recent).doesNotContain(cold);
    assertThat(page.tickets()).flatExtracting(TicketSummary::categories).containsExactly("Search");
    assertThat(store.displayRevision()).isEqualTo(revision);
    assertThat(store.historyLoaded()).isFalse();
  }
}
