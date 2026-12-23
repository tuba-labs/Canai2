package org.tubalabs.canai.app.ticket.cleanup;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo.Outcome;
import org.tubalabs.canai.integration.git.GitWorkspaceCleanup.Publication;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.tools.RepositoryFiles;

record TestedWorkspaces(TicketGitRepoStorage store, RepositoryFiles files, Path root) {
  static boolean candidate(Path entry) {
    final String name = entry.getFileName().toString();
    return name.equals("workspace") || name.startsWith("merge-") || name.startsWith("rework-")
        || name.startsWith("refreshed-") || name.startsWith("correction-")
        || name.startsWith("review-") || name.startsWith(".canai-retired-");
  }

  List<Publication> read(TicketId id) throws IOException {
    final TicketMetadata ticket = store.metadata(id);
    if (!ticket.type().implementation() || ticket.ready() || ticket.responseVersion() < 1
        || ticket.status() != TicketStatus.TEST && ticket.status() != TicketStatus.DONE
        || store.leases().current(id).isPresent() || store.repairs().pending(id).isPresent()
        || store.cancellations().current(id).isPresent()) {
      return List.of();
    }
    final List<TicketRefreshDbo> refreshes = store.refreshes().history(id);
    if (refreshes.stream().anyMatch(item -> item.outcome() == Outcome.STARTED)) {
      return List.of();
    }
    final List<Publication> history = new ArrayList<>();
    for (int iteration = 1; iteration <= ticket.responseVersion(); iteration++) {
      // The current merge may only be a pre-push checkpoint. Require the handoff copy.
      final Optional<TicketMergeDbo> saved = store.merges().find(id,
          TicketMergeDbo.testedKey(id, iteration));
      if (saved.isEmpty() || saved.get().verified().isEmpty()
          || saved.get().publicationIteration().orElse(iteration) != iteration) {
        return List.of();
      }
      final TicketMergeDbo merge = saved.orElseThrow();
      final MergeRefs refs = merge.inputs().orElseThrow();
      if (refs.tag().isPresent()
          || !refs.sourceBranch().equals(TicketBranchName.forTicket(ticket))) {
        return List.of();
      }
      history.add(new Publication(refs, merge.verified().orElseThrow(),
          merges(merge, refreshes, refs.target())));
    }
    return history;
  }

  // Mirror TicketMergePlan's attempt layout using recorded IDs only. Never search run payloads.
  private List<Path> merges(TicketMergeDbo merge, List<TicketRefreshDbo> refreshes, String target)
      throws IOException {
    final List<Path> attempts = new ArrayList<>();
    attempts.add(root);
    merge.reworkExchange().ifPresent(id -> attempts.add(root.resolve("rework-" + id)));
    refreshes.stream().filter(item -> item.outcome() == Outcome.RESTARTED)
        .forEach(item -> attempts.add(root.resolve("refreshed-" + item.id())));
    final List<Path> parents = new ArrayList<>(attempts);
    for (final DependencyReviewDbo review : store.reviews().history(merge.ticketId())) {
      if (review.choice() == DependencyReviewDbo.Choice.CORRECT) {
        attempts.forEach(path -> parents.add(path.resolve("correction-" + review.id())));
      }
    }
    merge.implementation().ifPresent(revision -> List.copyOf(parents).forEach(path ->
        parents.add(path.resolve("review-" + revision.exchange()))));
    final List<Path> result = new ArrayList<>();
    for (final Path parent : parents) {
      final Path checkout = parent.resolve("merge-" + target);
      if (files.directory(checkout)) {
        result.add(checkout);
      }
    }
    return result;
  }
}
