package org.tubalabs.canai.board.ticket.recovery;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;

@RequiredArgsConstructor
public final class TicketRecoveries {
  private final TicketGitRepoStorage store;
  private final ChildRecords<TicketRecoveryDbo> records;

  public List<TicketRecoveryDbo> history(TicketId id) {
    return records.requireAll(id).stream()
        .sorted(Comparator.comparingInt(link -> link.request().previous())).toList();
  }

  private List<TicketRecoveryDbo> attempts(TicketId id, UUID attempt) {
    return history(id).stream().filter(link -> link.request().original().equals(id)
        && link.request().attempt().equals(attempt)).toList();
  }

  public boolean linked(TicketId id, UUID attempt) {
    return !attempts(id, attempt).isEmpty();
  }

  public Optional<RecoveryStatus> latest(TicketId id, UUID attempt) {
    return attempts(id, attempt).reversed().stream().findFirst().map(this::inspect);
  }

  private RecoveryStatus inspect(TicketRecoveryDbo link) {
    final TicketId key = link.recovery();
    try {
      return store.readSnapshot(key, () -> {
        final TicketRecoveryDbo reverse = link.toBuilder().ticketId(key).build();
        if (records.find(key, link.id()).filter(reverse::equals).isEmpty()) {
          return RecoveryStatus.waiting(link, "Check the missing recovery association.", false);
        }
        return RecoveryStatus.inspect(store, link);
      });
    } catch (final NoSuchElementException missing) {
      return RecoveryStatus.waiting(link, "The recovery ticket is missing.", true);
    } catch (final TicketDataException unavailable) {
      return RecoveryStatus.waiting(link, "Recovery evidence is unavailable.", false);
    }
  }

  public RecoveryFailure requireCurrent(RecoveryRequest request) {
    final TicketId original = request.original();
    final TicketMetadata ticket = store.metadata(original);
    final List<TicketRecoveryDbo> previous = attempts(original, request.attempt());
    if (ticket.version() != request.version() || previous.size() != request.previous()
        || !previous.isEmpty() && !inspect(previous.getLast()).replaceable()) {
      throw changed();
    }
    return RecoveryFailure.current(store, ticket)
        .filter(failure -> failure.attempt().equals(request.attempt())).orElseThrow(
            TicketRecoveries::changed);
  }

  /** Reserve under both locks before publishing. A missing target can be explicitly replaced. */
  public void stage(TicketWrite write, RecoveryRequest request, TicketId recovery)
      throws IOException {
    final TicketRecoveryDbo link = new TicketRecoveryDbo(request.original(), UUID.randomUUID(),
        request, recovery);
    records.stage(write, link.toBuilder().ticketId(recovery).build(), Optional.empty());
    records.create(request.original(), () -> link);
  }

  /** Hold the evidence snapshot through the retry write on the already locked original. */
  public <T> T retry(TicketId id, UUID attempt, String confirmation, Supplier<T> queue) {
    final List<TicketRecoveryDbo> links = attempts(id, attempt);
    if (links.isEmpty()) {
      if (!confirmation.isEmpty()) {
        throw changed();
      }
      return queue.get();
    }
    final TicketRecoveryDbo link = links.getLast();
    return store.readSnapshot(link.recovery(), () -> {
      if (inspect(link).confirmation().filter(confirmation::equals).isEmpty()) {
        throw changed();
      }
      return queue.get();
    });
  }

  private static TicketOptimisticLockingException changed() {
    return new TicketOptimisticLockingException("Review the current failure and recovery first.");
  }
}
