package org.tubalabs.canai.app.ticket.execution;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo.Choice;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.git.GitMerges.Membership;

public record DependencyReview(TicketId prerequisite, String baseline, String verified,
                               String reviewed, String testing, String files, String diff,
                               UUID revision, boolean correctable) {
  static DependencyReview of(TicketMergeDbo change, String reviewed, String testing,
      Membership comparison, String context, boolean correctable) {
    final String evidence = context + "|" + change + "|" + reviewed + "|" + comparison;
    return new DependencyReview(change.ticketId(), change.inputs().orElseThrow().target(),
        change.verified().orElseThrow(), reviewed, testing, comparison.files(), comparison.diff(),
        UUID.nameUUIDFromBytes(evidence.getBytes(StandardCharsets.UTF_8)), correctable);
  }

  DependencyReviewDbo decide(TicketMetadata ticket, OffsetDateTime now, Choice choice,
      String feedback) {
    return new DependencyReviewDbo(ticket.id(), UUID.randomUUID(), ticket.version(), now, choice,
        prerequisite, baseline, verified, reviewed, testing, files, diff, feedback);
  }
}
