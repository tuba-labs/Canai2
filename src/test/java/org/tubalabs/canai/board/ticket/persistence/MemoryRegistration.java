package org.tubalabs.canai.board.ticket.persistence;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOriginDbo;
import org.tubalabs.canai.board.ticket.persistence.MemoryTickets.Failure;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.Origin;

@RequiredArgsConstructor
final class MemoryRegistration {
  private final MemoryRecords records;
  private final MemoryGoals goals;
  private final Random ids = new Random(1);
  final AtomicReference<Failure> failure = new AtomicReference<>();

  TicketId candidate() {
    return TicketId.generate(records.clock.instant(), ids);
  }

  TicketDbo register(TicketDraft draft, List<String> texts, String user, Optional<Origin> origin,
      List<TicketId> required) {
    if (draft.ready() && origin.flatMap(Origin::batch).isPresent()) {
      throw new IllegalArgumentException("Promoted tickets must start unready.");
    }
    final List<TicketId> links = required.stream().sorted(Comparator.comparing(TicketId::value))
        .toList();
    links.forEach(records::require);
    TicketId next = draft.candidateId().orElseGet(this::candidate);
    while (true) {
      final TicketId id = next;
      final Optional<TicketDbo> created = records.write(id, () -> {
        if (records.tickets.containsKey(id)) {
          return Optional.empty();
        }
        final TicketDbo ticket = draft.allocate(id, OffsetDateTime.now(records.clock));
        final Optional<TicketOriginDbo> source = origin.map(value -> new TicketOriginDbo(id,
            value.proposal(), value.investigation(), value.batch(), value.creation()));
        fail(Failure.BEFORE_REGISTRATION);
        goals.initialize(id, texts, user, ticket.created());
        source.ifPresent(records.origins::initialize);
        records.links.put(id, links);
        records.tickets.put(id, ticket);
        return Optional.of(ticket);
      });
      if (created.isPresent()) {
        fail(Failure.AFTER_REGISTRATION);
        return created.orElseThrow();
      }
      next = candidate();
    }
  }

  void fail(Failure point) {
    if (failure.compareAndSet(point, null)) {
      throw new TicketStorageException("Injected failure " + point);
    }
  }
}
