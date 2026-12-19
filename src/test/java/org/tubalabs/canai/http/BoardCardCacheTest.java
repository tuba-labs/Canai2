package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;

class BoardCardCacheTest extends TicketRepositoryFixture {
  private final ModelPricingService pricing = mock(ModelPricingService.class);
  private final BoardCardCache cache = new BoardCardCache(pricing);

  @Test
  void reusesUnchangedCardsAndInvalidatesOnlyTheAffectedSummaries() {
    final TicketDbo draft = create();
    final TicketDbo test = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.TEST).build());
    final List<BoardCard> before = cache.active(store);
    final BoardCard original = find(before, test.id());
    assertThat(find(cache.active(store), test.id())).isSameAs(original);

    store.goals().add(test.id(), 0, "Tester", "Works");
    final List<BoardCard> edited = cache.active(store);
    final BoardCard changed = find(edited, test.id());
    assertThat(changed).isNotSameAs(original);
    assertThat(changed.manual().orElseThrow().goals().total()).isOne();
    assertThat(find(edited, draft.id())).isSameAs(find(before, draft.id()));

    when(pricing.revision()).thenReturn(1L);
    final List<BoardCard> repriced = cache.active(store);
    assertThat(find(repriced, test.id())).isNotSameAs(changed);
    assertThat(find(repriced, draft.id())).isSameAs(find(before, draft.id()));
    store.refresh();
    assertThat(find(cache.active(store), draft.id())).isNotSameAs(find(before, draft.id()));
  }

  private static BoardCard find(List<BoardCard> cards, TicketId id) {
    return cards.stream().filter(card -> card.ticket().id().equals(id)).findFirst().orElseThrow();
  }
}
