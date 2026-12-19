package org.tubalabs.canai.board.investigation;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOriginDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Suggestions only. The ordinary editor validates and persists the user's selection. */
public final class LegacyDependencies {
  private LegacyDependencies() {
  }

  public static List<TicketId> review(TicketGitRepoStorage store, TicketOriginDbo origin,
      Conversation chat) {
    if (origin.batch().isPresent() || !origin.investigationId().equals(chat.header().id())) {
      return List.of();
    }
    for (final Turn turn : chat.turns()) {
      final List<PromotionDbo> matches = turn.promotions().stream()
          .filter(row -> row.id().equals(origin.id()) && row.ticketId().equals(origin.ticketId()))
          .toList();
      if (matches.size() == 1) {
        final int number = matches.getFirst().number();
        if (number < 1 || number > turn.proposals().size()
            || resolved(store, turn, number).filter(origin.ticketId()::equals).isEmpty()) {
          return List.of();
        }
        final List<TicketId> result = new ArrayList<>();
        for (final int earlier : turn.proposals().get(number - 1).dependsOn()) {
          final Optional<TicketId> target = resolved(store, turn, earlier);
          if (target.isEmpty()) {
            return List.of();
          }
          result.add(target.get());
        }
        store.dependencies().validate(origin.ticketId(), result);
        return List.copyOf(result);
      }
    }
    return List.of();
  }

  private static Optional<TicketId> resolved(TicketGitRepoStorage store, Turn turn, int number) {
    final List<PromotionDbo> matches = turn.promotions().stream()
        .filter(row -> row.number() == number).toList();
    if (matches.size() != 1 || !matches.getFirst().published()) {
      return Optional.empty();
    }
    final PromotionDbo receipt = matches.getFirst();
    return store.origins().find(receipt.ticketId(), receipt.id())
        .filter(origin -> origin.investigationId().equals(turn.message().investigationId()))
        .map(TicketOriginDbo::ticketId);
  }
}
