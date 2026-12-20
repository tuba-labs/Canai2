package org.tubalabs.canai.app.ticket.execution;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.tubalabs.canai.app.board.data.BoardReadiness.Source;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo.Outcome;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Pin;

/** Recovery attempts apply to a specific set of verified prerequisite revisions. */
record CheckoutRecoveryHistory(List<TicketRefreshDbo> attempts, List<TicketMergeDbo> required) {
  Optional<TicketRefreshDbo> unfinished() {
    return attempts.stream().filter(item -> item.outcome() == Outcome.STARTED).findFirst();
  }

  List<TicketRefreshDbo> matching() {
    final String key = requirements(required);
    return attempts.stream().filter(item -> item.requirements().equals(key)).toList();
  }

  static String summary(List<TicketRefreshDbo> matching) {
    if (matching.isEmpty()) {
      return "";
    }
    final TicketRefreshDbo last = matching.getLast();
    final Optional<TicketRefreshDbo> automatic = matching.stream()
        .filter(TicketRefreshDbo::automatic).findFirst();
    final String prior = automatic.map(attempt -> " Automatic refresh already attempted. "
        + outcome(attempt)).orElse("");
    return last.automatic() ? prior : prior + " Manual refresh attempted. " + outcome(last);
  }

  String prerequisites() {
    return required.stream().map(change -> change.ticketId().value())
        .collect(Collectors.joining(", "));
  }

  UUID revision(Source source, List<Pin> pins) {
    final String history = attempts.stream().map(item -> item.id() + "=" + item.outcome())
        .sorted().collect(Collectors.joining(","));
    final String evidence = source + "|" + requirements(required) + "|" + pins + "|" + history;
    return UUID.nameUUIDFromBytes(evidence.getBytes(StandardCharsets.UTF_8));
  }

  static String requirements(List<TicketMergeDbo> required) {
    return required.stream()
        .map(change -> change.ticketId() + "=" + change.verified().orElseThrow())
        .sorted().collect(Collectors.joining(","));
  }

  private static String outcome(TicketRefreshDbo attempt) {
    return switch (attempt.outcome()) {
      case CONFLICT -> "Resolve conflicting changes in the ticket workspace.";
      case FAILED -> "Refresh failed. Check the preserved checkout and Git refs.";
      case INTERRUPTED, STARTED -> "Refresh interrupted. Inspect the preserved checkout.";
      case RESTARTED -> "Checkout restarted.";
    };
  }
}
