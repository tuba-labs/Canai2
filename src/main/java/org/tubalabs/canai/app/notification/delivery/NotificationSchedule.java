package org.tubalabs.canai.app.notification.delivery;

import java.io.IOException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.NotificationEvents;
import org.tubalabs.canai.app.notification.delivery.DeliveryDbo.Conversation;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "canai.engine.enabled", matchIfMissing = true)
final class NotificationSchedule {
  private final RestartAdmission admission;
  private final BoardBaseService boards;
  private final NotificationEvents events;
  private final DeliveryRepository deliveries;
  private final NotificationDelivery delivery;
  private final NotificationProblems problems;
  private final AtomicBoolean running = new AtomicBoolean();

  @Scheduled(fixedDelay = 5000)
  void poll() {
    admission.delivery().ifPresent(this::start);
  }

  private void start(Permit permit) {
    if (!running.compareAndSet(false, true)) {
      permit.close();
      return;
    }
    try {
      Thread.startVirtualThread(() -> {
        try (permit) {
          try {
            boards.list().forEach(events::replay);
            problems.storage("/replay", false);
          } catch (final IOException failure) {
            problems.storage("/replay", true);
          }
          dispatch(System.currentTimeMillis());
        } catch (final IOException | RuntimeException failure) {
          problems.storage("", true);
        } finally {
          running.set(false);
        }
      });
    } catch (final RuntimeException | Error failure) {
      running.set(false);
      permit.close();
      throw failure;
    }
  }

  /** The oldest unconfirmed revision owns the conversation until its outcome is known. */
  void dispatch(long now) throws IOException {
    final Map<Conversation, DeliveryDbo> first = new LinkedHashMap<>();
    deliveries.pending().stream().sorted(Comparator.comparingInt(DeliveryDbo::revision))
        .forEach(row -> first.putIfAbsent(row.conversation(), row));
    problems.storage("", false);
    try (final ExecutorService workers = Executors.newFixedThreadPool(8,
        Thread.ofVirtual().factory())) {
      for (final DeliveryDbo row : first.values()) {
        workers.execute(() -> admission.delivery().ifPresent(permit -> {
          try (permit) {
            delivery.advance(row, now);
          } catch (final IOException | RuntimeException failure) {
            problems.storage("", true);
          }
        }));
      }
    }
  }
}
