package org.tubalabs.canai.board.ticket.persistence.testablegoal;

import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.board.ticket.recovery.TicketRecoveries;

@RequiredArgsConstructor
public final class TicketTesting {
  private final IoSupplier<BoardSettingsDbo> settings;
  private final TicketRecoveries recoveries;

  /** Only this ticket-specific part can be cached with the card. */
  public boolean eligible(TicketMetadata ticket) {
    return ticket.aiTests() && recoveries.history(ticket.id()).stream()
        .noneMatch(link -> link.recovery().equals(ticket.id()));
  }

  public boolean aiOnly(TicketMetadata ticket) {
    return ticket.aiTests() && enabled() && eligible(ticket);
  }

  public boolean enabled() {
    try {
      return settings.get().aiOnlyTesting();
    } catch (final IOException e) {
      throw new TicketStorageException("Could not read ticket testing settings.", e);
    }
  }

  void requireHumanTesting(TicketMetadata ticket) {
    if (aiOnly(ticket)) {
      throw new TicketOptimisticLockingException("This ticket uses AI-only testing.");
    }
  }
}
