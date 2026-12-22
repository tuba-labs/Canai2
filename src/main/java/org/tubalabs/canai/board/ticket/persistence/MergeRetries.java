package org.tubalabs.canai.board.ticket.persistence;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPublicationDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketRetryDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** A merge starts on entry to MERGING. Retries and interviews stay in that step. */
public record MergeRetries(TicketGitRepoStorage store) {
  private static final int LIMIT = 3;

  public void targetChanged(TicketLeaseDbo lease, TicketDiagnosticDbo diagnostic) {
    final TicketId id = lease.ticketId();
    store.readConsistently(id, () -> {
      store.leases().check(lease);
      final TicketMetadata ticket = store.metadata(id);
      final Optional<TicketRetryDbo> publication = store.currentRetry(id)
          .filter(retry -> retry.id().equals(diagnostic.id()));
      if (!testingMerge(ticket) || !id.equals(diagnostic.ticketId())
          || !store.currentReply(id, store.publications().exchange(id, diagnostic.id()))
          || publication.isEmpty() && (ticket.ready() || store.blocker(id).isPresent()
              || store.retry(id, diagnostic.id()).isPresent()
              || store.prompts().diagnostic(id, diagnostic.id()).isPresent())) {
        throw new TicketOptimisticLockingException("The merge reply changed.");
      }
      final int count = previousRetries(id);
      final String reason = "Testing changed before publication. No push attempted. ";
      final boolean exhausted = count >= LIMIT;
      final TicketWorkFailureDbo failure = exhausted
          ? new TicketWorkFailureDbo(id, diagnostic.id(),
              reason + "All " + LIMIT + " automatic merge retries used.",
              Kind.MERGE_RETRIES_EXHAUSTED)
          : new TicketWorkFailureDbo(id, diagnostic.id(),
              reason + "Automatic merge retry " + (count + 1) + " of " + LIMIT + " queued.",
              Kind.VERIFICATION);
      if (publication.isPresent()) {
        store.publications().failed(publication.orElseThrow(), diagnostic, failure.kind(),
            failure.explanation(), exhausted ? Optional.empty() : Optional.of(count + 1));
      } else if (exhausted) {
        store.recordWorkFailure(failure, Optional.of(diagnostic));
      } else {
        store.queueAutomaticRetry(failure, diagnostic, count + 1);
      }
      return null;
    });
  }

  private int previousRetries(TicketId id) {
    final List<TicketTransitionDbo> changes = store.history().transitions(id);
    final long entered = changes.isEmpty() ? 0 : changes.getLast().ticketVersion();
    return retries(id).filter(retry -> retry.ticketVersion() > entered)
        .flatMap(retry -> retry.automaticMergeRetry().stream()).max(Integer::compareTo).orElse(0);
  }

  public Optional<String> progress(TicketMetadata ticket) {
    if (!testingMerge(ticket)) {
      return Optional.empty();
    }
    // startWork consumes readiness and advances the version once.
    final long queued = ticket.ready() ? ticket.version() : ticket.version() - 1;
    return retries(ticket.id()).filter(retry -> retry.ticketVersion() == queued)
        .flatMap(retry -> retry.automaticMergeRetry().stream()).findFirst()
        .map(number -> "Retrying merge (" + number + " of " + LIMIT + ")");
  }

  private Stream<TicketRetryDbo> retries(TicketId id) {
    final Stream<TicketRetryDbo> publications = store.publications().records().requireAll(id)
        .stream().map(TicketPublicationDbo::retry).flatMap(Optional::stream);
    return Stream.concat(publications, store.prompts().history(id).reversed().stream()
        .map(exchange -> exchange.request())
        .filter(request -> request.type() == PromptType.MERGE
            || request.type() == PromptType.MERGE_RESUME)
        .flatMap(request -> store.retry(id, request.id()).stream()));
  }

  private static boolean testingMerge(TicketMetadata ticket) {
    return ticket.status() == TicketStatus.RUNNING && ticket.releaseCandidate().isEmpty()
        && ticket.ticketSubState().orElse(null) == TicketStatus.RUNNING.substate().MERGING;
  }
}
