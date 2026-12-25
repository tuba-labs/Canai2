package org.tubalabs.canai.app.notification.delivery;

import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.BlogAnnouncements;
import org.tubalabs.canai.app.notification.NotificationEvents;
import org.tubalabs.canai.app.notification.settings.NotificationFixture;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.report.ReportOutbox;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.integration.notification.NotificationProvider;
import org.tubalabs.canai.tools.RepositoryYaml;

/** Real events and queues without a periodic timer. Each worker starts only when released. */
public final class DeliveryFixture {
  public final Queue<Runnable> jobs = new ConcurrentLinkedQueue<>();
  public final NotificationSettings settings;
  public final NotificationProblems problems;
  public final NotificationQueue queue;
  public final BoardSettingsManager boardSettings = mock(BoardSettingsManager.class);
  final DeliveryRepository deliveries;
  final NotificationSchedule schedule;

  public DeliveryFixture(AnnotationConfigApplicationContext events, CanaiRuntimeDirectory runtime,
      BoardBaseService boards, RestartAdmission admission, Clock clock,
      NotificationProvider... providers) {
    TestPropertyValues.of("canai.engine.enabled=true").applyTo(events);
    final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());
    settings = NotificationFixture.settings(runtime, yaml, providers);
    deliveries = new DeliveryRepository(runtime, yaml);
    problems = new NotificationProblems(deliveries, settings);
    queue = new NotificationQueue(settings, deliveries, events);
    final NotificationEvents listener = new NotificationEvents(new BlogAnnouncements(queue),
        new ReportOutbox(boards, boardSettings), problems);
    final NotificationDelivery delivery = new NotificationDelivery(settings, deliveries,
        (url, revision) -> true, new DeliveryAttempt(deliveries, mock(BoardHookSettings.class)));
    schedule = new NotificationSchedule(admission, boards, listener, deliveries, delivery,
        problems, clock, jobs::add);
    events.registerBean(NotificationSchedule.class, () -> schedule);
    events.registerBean(NotificationEvents.class, () -> listener);
    events.registerBean(DeliveryRepository.class, () -> deliveries);
    events.registerBean(NotificationProblems.class, () -> problems);
  }

  public void poll() {
    schedule.poll();
    runJobs();
  }

  public void runJobs() {
    for (int count = 0; !jobs.isEmpty(); count++) {
      if (count >= 100) {
        throw new AssertionError("Unexpected notification retry loop");
      }
      jobs.remove().run();
    }
  }
}
