package org.tubalabs.canai.http.ticket;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.http.ticket.TicketGitLinks.Reference;

/** Only a testing handoff can have a previous testing result. */
record MergeView(TicketMergeDbo checkpoint, Optional<String> previousResult) {
  MergeView(TicketMergeDbo checkpoint) {
    this(checkpoint, Optional.empty());
  }

  public List<Reference> comparisons(TicketGitLinks links) {
    if (checkpoint.verified().isEmpty()) {
      return List.of();
    }
    final String result = checkpoint.verified().orElseThrow();
    final List<Reference> comparisons = new ArrayList<>();
    checkpoint.inputs().flatMap(refs -> links.compare("Compare changes", refs.target(), result))
        .ifPresent(comparisons::add);
    previousResult.flatMap(base -> links.compare("Compare with previous version", base, result))
        .ifPresent(comparisons::add);
    return List.copyOf(comparisons);
  }
}
