package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketReferenceDbo;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;

/** Human navigation only. Serialize edits with registration and deletion. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class TicketReferences {
  private final TicketBoard board;
  private final TicketDependencies lock;
  private final ChildRecords<TicketReferenceDbo> records;

  public List<TicketId> list(TicketId owner) {
    return targets(links(owner));
  }

  private static List<TicketId> targets(List<TicketReferenceDbo> links) {
    return links.stream().map(TicketReferenceDbo::target)
        .sorted(Comparator.comparing(TicketId::value)).toList();
  }

  private List<TicketReferenceDbo> links(TicketId owner) {
    return records.requireAll(owner).stream().filter(this::paired).toList();
  }

  // A crash between appends must never expose a one-way link. Look up only the
  // named child on the named peer, including when reading a pinned display view.
  private boolean paired(TicketReferenceDbo link) {
    if (board.view != null && board.view.get(link.target()) == null) {
      return !board.view.loaded() || board.view.unavailable().contains(link.target());
    }
    try {
      return records.find(link.target(), link.id()).filter(link.reverse()::equals).isPresent();
    } catch (final NoSuchElementException removed) {
      return false;
    }
  }

  public void replace(TicketId owner, List<TicketId> expected, List<TicketId> selected) {
    synchronized (lock) {
      board.at(owner, directory -> {
        final Change change = prepare(owner, expected, selected);
        try (final TicketWrite write = board.writes().begin(owner, directory)) {
          change.stage(owner, write);
          write.update();
        }
        return null;
      });
    }
  }

  Change prepare(TicketId owner, List<TicketId> expected, List<TicketId> selected) {
    final List<TicketReferenceDbo> before = links(owner);
    if (!targets(before).equals(expected)) {
      throw new TicketOptimisticLockingException("See references changed. Reopen the ticket.");
    }
    if (selected.contains(owner)) {
      throw new IllegalArgumentException("Choose another ticket in See.");
    }
    return new Change(before.stream().filter(link -> !selected.contains(link.target())).toList(),
        selected.stream().distinct().filter(id -> !expected.contains(id)).toList());
  }

  public void validate(List<TicketId> targets) {
    for (final TicketId id : targets) {
      if (board.locations.find(id).isEmpty()) {
        throw new IllegalArgumentException("Choose an available ticket on this board in See.");
      }
      board.readAt(id, directory -> {
        try {
          board.beforeWrite.accept(id);
        } catch (final TicketOptimisticLockingException locked) {
          throw new IllegalArgumentException("Wait for the active release before linking " + id,
              locked);
        }
        return board.metadata(directory);
      });
    }
  }

  Change initial(List<TicketId> selected) {
    return new Change(List.of(), selected.stream().distinct().toList());
  }

  // The owner is already committed. A failed cleanup cannot make the link visible
  // or justify retrying the editor submission.
  private void discardReverse(TicketReferenceDbo link) {
    try {
      records.delete(link.target(), link.id());
    } catch (final TicketStorageException | TicketOptimisticLockingException failure) {
      board.problems.invalid(board.writes().pending(link.target()),
          "Could not clean up removed See reference " + link.id(), failure);
    }
  }

  @RequiredArgsConstructor
  final class Change {
    private final List<TicketReferenceDbo> removed;
    private final List<TicketId> added;

    // Prepare reverse additions first. The owner's single event activates all
    // additions and deactivates all removals together, even across restarts.
    void stage(TicketId owner, TicketWrite write) throws IOException {
      validate(added);
      validate(targets(removed));
      for (final TicketId peer : added) {
        final TicketReferenceDbo link = new TicketReferenceDbo(owner, UUID.randomUUID(), peer);
        records.stage(write, link, Optional.empty());
        records.create(peer, link::reverse);
      }
      for (final TicketReferenceDbo link : removed) {
        records.stageRemoval(write, link.id());
        write.afterCommit(() -> discardReverse(link));
      }
    }
  }
}
