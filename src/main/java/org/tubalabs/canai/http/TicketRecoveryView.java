package org.tubalabs.canai.http;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.recovery.RecoveryRequest;
import org.tubalabs.canai.board.ticket.recovery.RecoveryStatus;

/** A linked ticket can change independently of the paused original. */
public record TicketRecoveryView(Optional<RecoveryStatus> status, Optional<String> request) {
  static Optional<TicketRecoveryView> onBoard(TicketGitRepoStorage store, BoardCard card) {
    try {
      return card.recoveryAttempt().map(attempt -> read(store, card.ticket(), attempt));
    } catch (final TicketDataException unavailable) {
      return Optional.empty();
    }
  }

  public static TicketRecoveryView read(TicketGitRepoStorage store, TicketMetadata ticket,
      UUID attempt) {
    final Optional<RecoveryStatus> status = store.recoveries().latest(ticket.id(), attempt);
    if (status.isPresent() && !status.get().replaceable()) {
      return new TicketRecoveryView(status, Optional.empty());
    }
    final int previous = status.map(item -> item.link().request().previous() + 1).orElse(0);
    final RecoveryRequest request = new RecoveryRequest(ticket.id(), ticket.version(), attempt,
        previous);
    return new TicketRecoveryView(status, Optional.of(request.reference()));
  }
}
