package org.tubalabs.canai.board.ticket.persistence;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.combine.MergeReview;
import org.tubalabs.canai.board.ticket.combine.MergeReview.Redirect;
import org.tubalabs.canai.board.ticket.combine.MergeSource;

record TicketMergePreview(TicketBoard board, TicketGitRepoStorage store) {
  MergeReview review(TicketType type, Map<TicketId, Long> selected) {
    final List<MergeSource> sources = new ArrayList<>();
    final List<TicketMetadata> excluded = new ArrayList<>();
    final List<String> blockers = new ArrayList<>();
    final Set<TicketId> ids = new LinkedHashSet<>();
    final Set<TicketId> external = new LinkedHashSet<>();
    for (final TicketId id : selected.keySet()) {
      store.readSnapshot(id, () -> {
        final TicketDbo ticket = store.tickets().find(id).orElseThrow();
        if (ticket.status() != TicketStatus.TODO || ticket.version() != selected.get(id)) {
          throw new TicketOptimisticLockingException(id + " changed. Select the tickets again.");
        }
        if (ticket.type() != TicketType.IMPLEMENTATION) {
          excluded.add(ticket.metadata());
        } else {
          ids.add(id);
          final MergeSource source = new MergeSource(ticket, store.mergeChildren(id), sequence(id));
          sources.add(source);
          external.addAll(source.prerequisites());
          checkWritable(id, blockers);
        }
        return null;
      });
    }
    external.removeAll(ids);
    final List<Redirect> redirects = redirects(ids, blockers);
    validate(ids, external, redirects, blockers);
    return new MergeReview(type, sources, excluded, redirects, List.copyOf(external), blockers);
  }

  private List<Redirect> redirects(Set<TicketId> ids, List<String> blockers) {
    final List<Redirect> redirects = new ArrayList<>();
    for (final TicketId id : board.indexed(board.locations::activeIds)) {
      if (!ids.contains(id)) {
        store.readSnapshot(id, () -> {
          final List<TicketId> links = store.dependencies().list(id);
          if (links.stream().anyMatch(ids::contains)) {
            checkWritable(id, blockers);
            redirects.add(new Redirect(store.metadata(id), links, sequence(id)));
          }
          return null;
        });
      }
    }
    return redirects;
  }

  private long sequence(TicketId id) {
    return board.readAt(id, board.files()::sequence);
  }

  private void checkWritable(TicketId id, List<String> blockers) {
    if (store.leases().current(id).isPresent()) {
      blockers.add("A worker has claimed " + id + ". Wait for it to finish.");
    }
    store.batches().pending(id).ifPresent(blockers::add);
    board.beforeWrite.accept(id);
  }

  // A new cycle must pass through a redirected edge. Expand the replacement to its
  // parents and let the normal validator walk active, archived and accepted tickets.
  private void validate(Set<TicketId> ids, Set<TicketId> external, List<Redirect> redirects,
      List<String> blockers) {
    try {
      store.dependencies().validateNew(List.copyOf(external));
      for (final Redirect redirect : redirects) {
        final Set<TicketId> parents = new LinkedHashSet<>(redirect.before());
        parents.removeAll(ids);
        parents.addAll(external);
        if (parents.contains(redirect.ticket().id())) {
          blockers.add("Dependency cycle. " + redirect.ticket().id()
              + " would both depend on and be required by the merged ticket.");
        } else {
          store.dependencies().validate(redirect.ticket().id(), List.copyOf(parents));
        }
      }
    } catch (final InvalidPrerequisite e) {
      blockers.add(e.getMessage());
    }
  }
}
