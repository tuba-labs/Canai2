package org.tubalabs.canai.app.notification.problems;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.OperationalAlert;
import org.tubalabs.canai.app.notification.delivery.NotificationQueue;
import org.tubalabs.canai.app.notification.problems.BoardIssue.Area;
import org.tubalabs.canai.app.notification.problems.BoardProblemSource.Snapshot;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.View;

@Component
@RequiredArgsConstructor
final class BoardProblemAlerts {
  private final NotificationSettings settings;
  private final BoardProblemSource source;
  private final ProblemWatchRepository repository;
  private final NotificationQueue queue;

  void scan(BoardBaseDbo board) throws IOException {
    final List<View> subscribers = settings.list(board.id()).stream()
        .filter(view -> view.destination().enabled() && view.destination().events().boardProblem())
        .toList();
    if (subscribers.isEmpty()) {
      return;
    }
    final Snapshot snapshot = source.read(board);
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
        view.problemSubscription());
    final boolean baseline = !repository.initialized(watch);
    final Map<UUID, ProblemOccurrenceDbo> active = repository.active(id);
    for (final BoardIssue issue : snapshot.issues().stream().distinct().toList()) {
      final UUID fingerprint = issue.fingerprint();
      final ProblemOccurrenceDbo row = active.containsKey(fingerprint)
          ? active.remove(fingerprint) : begin(id, issue, baseline);
      if (row.pending()) {
        if (!baseline) {
          final OperationalAlert alert = issue.alert(row.occurrence());
          queue.standalone(board.id(), view, alert.source(),
              alert.message(board.id(), board.name(), view.destination()));
        }
        repository.save(row.toBuilder().pending(false).build());
      }
    }
    for (final ProblemOccurrenceDbo row : active.values()) {
      if (!snapshot.unknown().contains(row.area())) {
        repository.resolve(row);
      }
    }
    if (baseline && !snapshot.unknown().contains(Area.TICKETS)) {
      repository.initialize(watch);
    }
  }

  /** Save the occurrence before enqueue so a lost write acknowledgement reuses its key. */
  private ProblemOccurrenceDbo begin(UUID watch, BoardIssue issue, boolean baseline)
      throws IOException {
    final ProblemOccurrenceDbo row = new ProblemOccurrenceDbo(watch, issue.fingerprint(),
        issue.area(), UUID.randomUUID(), !baseline);
    repository.save(row);
    return row;
  }
}
