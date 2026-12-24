package org.tubalabs.canai.app.notification.problems;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.OperationalAlert;
import org.tubalabs.canai.app.notification.delivery.NotificationQueue;
import org.tubalabs.canai.app.notification.problems.BoardProblemSource.Snapshot;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.View;

@Component
@RequiredArgsConstructor
final class BoardProblemAlerts {
  private final NotificationSettings settings;
  private final BoardProblemCache cache;
  private final ProblemWatchRepository repository;
  private final NotificationQueue queue;

  void scan(BoardBaseDbo board) throws IOException {
    final List<View> subscribers = settings.list(board.id()).stream()
        .filter(view -> view.destination().enabled() && view.destination().events().boardProblem())
        .toList();
    if (subscribers.isEmpty()) {
      return;
    }
    final Optional<Snapshot> current = cache.snapshot(board);
    if (current.isEmpty()) {
      return;
    }
    final Snapshot snapshot = current.orElseThrow();
    IOException firstFailure = null;
    for (final View view : subscribers) {
      try {
        observe(board, view, snapshot);
      } catch (final IOException failure) {
        if (firstFailure == null) {
          firstFailure = failure;
        } else {
          firstFailure.addSuppressed(failure);
        }
      }
    }
    if (firstFailure != null) {
      throw firstFailure;
    }
  }

  private void observe(BoardBaseDbo board, View view, Snapshot snapshot) throws IOException {
    final UUID id = ProblemWatchDbo.key(board.id(), view.destination().id());
    final ProblemWatchDbo watch = new ProblemWatchDbo(id, board.id(), view.destination().id(),
        view.problemSubscription(), false, false);
    final Optional<ProblemWatchDbo> previous = repository.find(watch);
    final Map<UUID, ProblemOccurrenceDbo> active = repository.active(id);
    for (final BoardIssue issue : snapshot.issues().stream().distinct().toList()) {
      final UUID fingerprint = issue.fingerprint();
      final ProblemOccurrenceDbo row = active.containsKey(fingerprint)
          ? active.remove(fingerprint) : begin(id, issue, previous);
      enqueue(board, view, previous, row);
    }
    for (final ProblemOccurrenceDbo row : active.values()) {
      enqueue(board, view, previous, row);
      if (!snapshot.unknown().contains(row.area())) {
        repository.resolve(row);
      }
    }
    final ProblemWatchDbo updated = previous.orElse(watch).afterScan(snapshot.unknown());
    if (previous.filter(updated::equals).isEmpty()) {
      repository.save(updated);
    }
  }

  /** Persist only the safe projection, so enqueue can recover even after the problem clears. */
  private ProblemOccurrenceDbo begin(UUID watch, BoardIssue issue,
      Optional<ProblemWatchDbo> previous) throws IOException {
    final Optional<OperationalAlert> pending = previous.filter(row -> row.observed(issue.area()))
        .map(ignored -> issue.alert(UUID.randomUUID()));
    final ProblemOccurrenceDbo row = new ProblemOccurrenceDbo(watch, issue.fingerprint(),
        issue.area(), pending);
    repository.save(row);
    return row;
  }

  private void enqueue(BoardBaseDbo board, View view, Optional<ProblemWatchDbo> previous,
      ProblemOccurrenceDbo row) throws IOException {
    if (row.pending().isEmpty()) {
      return;
    }
    if (previous.filter(watch -> watch.observed(row.area())).isPresent()) {
      final OperationalAlert alert = row.pending().orElseThrow();
      queue.standalone(board.id(), view, alert.source(),
          alert.message(board.id(), board.name(), view.destination()));
    }
    repository.save(row.toBuilder().pending(Optional.empty()).build());
  }
}
