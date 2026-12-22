package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;

@Slf4j
@RequiredArgsConstructor
public final class TicketTimeLog {
  private final ChildRecords<TicketTimeDbo> entries;

  private Consumer<TicketTimeDbo> listener = ignored -> {};

  public void onChange(Consumer<TicketTimeDbo> listener) {
    this.listener = listener;
  }

  private void published(TicketTimeDbo event) {
    try {
      listener.accept(event);
    } catch (final RuntimeException unavailable) {
      log.warn("Could not observe timing change.");
    }
  }

  public List<TicketTimeDbo> history(TicketId ticket) {
    return entries.list(ticket).stream().sorted(Comparator
        .comparingLong(TicketTimeDbo::ticketVersion)
        .thenComparing(event -> event.at().toInstant())
        .thenComparing(TicketTimeDbo::phase)).toList();
  }

  public OffsetDateTime now() {
    return entries.board().now();
  }

  public void stage(TicketWrite write, TicketId id, long version, OffsetDateTime at, Phase phase)
      throws IOException {
    final TicketTimeDbo event = new TicketTimeDbo(id, UUID.randomUUID(), version, at, phase);
    entries.stage(write, event, Optional.empty());
    write.afterCommit(() -> published(event));
  }

  void changed(TicketWrite write, TicketDbo ticket, OffsetDateTime now) throws IOException {
    final Phase phase;
    if (ticket.status() == TicketStatus.TODO) {
      if (!ticket.ready() && ticket.version() == 1) {
        return;
      }
      phase = ticket.ready() ? Phase.READY : Phase.PAUSED;
    } else if (ticket.status() == TicketStatus.TEST) {
      phase = Phase.MANUAL_TEST;
    } else if (ticket.status() == TicketStatus.DONE) {
      phase = Phase.DONE;
    } else if (ticket.health().filter(state -> state.paused()).isPresent()) {
      phase = Phase.PAUSED;
    } else if (ticket.ready()) {
      phase = Phase.QUEUED;
    } else {
      phase = Phase.WORKING;
    }
    stage(write, ticket.id(), ticket.version(), now, phase);
  }

  void deleted(TicketMetadata ticket) {
    if (ticket.ready()) {
      published(new TicketTimeDbo(ticket.id(), UUID.randomUUID(), ticket.version(), now(),
          Phase.PAUSED));
    }
  }

  /** Worker admission has no accompanying core edit. */
  public void record(TicketDbo ticket, Phase phase) {
    record(ticket, phase, now());
  }

  public void record(TicketDbo ticket, Phase phase, OffsetDateTime at) {
    published(entries.create(ticket.id(), () -> new TicketTimeDbo(ticket.id(), UUID.randomUUID(),
        ticket.version(), at, phase)));
  }
}
