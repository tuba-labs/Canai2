package org.tubalabs.canai.board.ticket.work;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.git.MergeRefs;

/** The pinned source and verified publication checkpoint for this ticket. */
@Builder(toBuilder = true)
public record TicketMergeDbo(TicketId ticketId, UUID id, String source,
                             Optional<MergeRefs> inputs, Optional<String> verified,
                             Optional<UUID> reworkExchange, Optional<UUID> knowledgeExchange,
                             Optional<UUID> reportExchange, Optional<TicketId> replacement,
                             Optional<ImplementationRevision> implementation,
                             Optional<Integer> publicationIteration,
                             Optional<TicketId> withdrawalOf, boolean reviewOnly,
                             Optional<String> knowledgeNotice)
    implements TicketChild {
  public TicketMergeDbo(TicketId ticketId, UUID id, String source, Optional<MergeRefs> inputs,
      Optional<String> verified) {
    this(ticketId, id, source, inputs, verified, Optional.empty(), Optional.empty(),
        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
        false, Optional.empty());
  }

  public TicketMergeDbo {
    knowledgeNotice = knowledgeNotice == null ? Optional.empty() : knowledgeNotice;
    withdrawalOf = withdrawalOf == null ? Optional.empty() : withdrawalOf;
    reworkExchange = reworkExchange == null ? Optional.empty() : reworkExchange;
    knowledgeExchange = knowledgeExchange == null ? Optional.empty() : knowledgeExchange;
    reportExchange = reportExchange == null ? Optional.empty() : reportExchange;
    replacement = replacement == null ? Optional.empty() : replacement;
    publicationIteration = publicationIteration == null ? Optional.empty() : publicationIteration;
    implementation = implementation == null ? Optional.empty() : implementation;
    if (reviewOnly && (inputs.isPresent() || verified.isPresent() || implementation.isEmpty()
        || publicationIteration.isEmpty())) {
      throw new IllegalArgumentException("Review without publication requires a reply and iteration.");
    }
    if (!MergeRefs.validCommit(source) || inputs.filter(refs -> !source.equals(refs.source()))
        .isPresent() || verified.filter(sha -> inputs.isEmpty() || !MergeRefs.validCommit(sha))
        .isPresent()) {
      throw new IllegalArgumentException("Inconsistent merge checkpoint.");
    }
  }

  /** Ticket-only evidence can have an implementation revision without a public report. */
  public Optional<UUID> screenshotExchange() {
    return reportExchange.or(() -> implementation.map(ImplementationRevision::exchange));
  }

  /** Retain the failed inputs even when the active checkpoint is replaced or refreshed. */
  public static UUID automaticReworkKey(TicketId id) {
    return UUID.nameUUIDFromBytes(("automatic-rework:" + id.value())
        .getBytes(StandardCharsets.UTF_8));
  }

  public static UUID testedKey(TicketId id, int iteration) {
    return UUID.nameUUIDFromBytes(("tested:" + id.value() + ":" + iteration)
        .getBytes(StandardCharsets.UTF_8));
  }

  public static UUID key(TicketId id) {
    return UUID.nameUUIDFromBytes(("merge:" + id.value()).getBytes(StandardCharsets.UTF_8));
  }
}
