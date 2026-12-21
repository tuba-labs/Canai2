package org.tubalabs.canai.app.notification.delivery;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.app.notification.delivery.DeliveryDbo.Conversation;
import org.tubalabs.canai.app.notification.delivery.DeliveryDbo.State;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;

/** Reserve at most eight independent conversations. Leave the backlog on disk at cutoff. */
@RequiredArgsConstructor
final class NotificationDispatch {
  private final RestartAdmission admission;
  private final DeliveryRepository deliveries;
  private final NotificationDelivery delivery;
  private final NotificationProblems problems;
  private final Executor executor;
  private final Runnable wake;
  private final LongSupplier clock;
  private final Set<Conversation> active = new HashSet<>();
  private final Queue<DeliveryDbo> waiting = new ArrayDeque<>();

  /** Hold the same lock through snapshot and reservation so a completed send cannot be replayed. */
  synchronized void dispatch() throws IOException {
    final Map<Conversation, DeliveryDbo> first = new LinkedHashMap<>();
    deliveries.pending().stream().sorted(Comparator.comparingInt(DeliveryDbo::revision))
        .forEach(row -> first.putIfAbsent(row.conversation(), row));
    problems.storage("", false);
    final long now = clock.getAsLong();
    waiting.clear();
    first.forEach((conversation, row) -> {
      if (!active.contains(conversation) && (row.due() <= now || row.state() == State.UNAVAILABLE)) {
        waiting.add(row);
      }
    });
    startAvailable();
  }

  private void startAvailable() {
    while (!waiting.isEmpty() && active.size() < 8) {
      final Optional<Permit> granted = admission.reconciliation();
      if (granted.isEmpty()) {
        waiting.clear();
        return;
      }
      final Permit permit = granted.orElseThrow();
      final DeliveryDbo row = waiting.remove();
      active.add(row.conversation());
      try {
        executor.execute(() -> send(row, permit));
      } catch (final RuntimeException | Error failure) {
        active.remove(row.conversation());
        permit.close();
        throw failure;
      }
    }
  }

  private void send(DeliveryDbo row, Permit permit) {
    try (permit) {
      try {
        delivery.advance(row, clock.getAsLong());
      } catch (final IOException | RuntimeException failure) {
        problems.storage("", true);
      } finally {
        finished(row);
      }
    }
  }

  private synchronized void finished(DeliveryDbo row) {
    active.remove(row.conversation());
    if (deliveries.hasSuccessor(row)) {
      wake.run();
    }
    startAvailable();
  }
}
