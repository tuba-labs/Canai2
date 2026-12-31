package org.tubalabs.canai.board.ticket.persistence;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketReferenceDbo;
import org.tubalabs.canai.board.ticket.combine.MergeReview;

/** Local commit intent. No ticket snapshots or payloads. */
record TodoMergeDbo(TicketId replacement, String user, List<Original> originals,
                    List<Dependent> dependents) {
  static TodoMergeDbo prepare(TicketId replacement, String user, MergeReview review) {
    return new TodoMergeDbo(replacement, user, review.sources().stream()
        .map(s -> new Original(s.id(), s.sequence(), UUID.randomUUID())).toList(),
        review.redirects().stream()
            .map(d -> new Dependent(d.ticket().id(), d.sequence())).toList());
  }

  Set<TicketId> affected() {
    return Stream.concat(Stream.of(replacement), Stream.concat(
        originals.stream().map(Original::id), dependents.stream().map(Dependent::id)))
        .collect(Collectors.toUnmodifiableSet());
  }

  record Original(TicketId id, long sequence, UUID link) {
    TicketReferenceDbo reference(TicketId replacement) {
      return new TicketReferenceDbo(replacement, link, id);
    }
  }

  record Dependent(TicketId id, long sequence) {
  }
}
