package org.tubalabs.canai.app.notification;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.delivery.NotificationProblems;
import org.tubalabs.canai.app.notification.delivery.NotificationQueue;
import org.tubalabs.canai.app.report.ReportOutbox;
import org.tubalabs.canai.app.report.ReportPublished;
import org.tubalabs.canai.app.settings.HookFailed;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;

@Component
@RequiredArgsConstructor
public final class NotificationEvents {
  private final NotificationQueue queue;
  private final BlogAnnouncements announcements;
  private final ReportOutbox outbox;
  private final NotificationProblems problems;

  @EventListener
  void published(ReportPublished event) {
    try {
      announcements.accept(event);
      outbox.acknowledge(event);
    } catch (final IOException | RuntimeException failure) {
      problems.storage(event.board(), true);
    }
  }

  public void replay(BoardBaseDbo board) {
    try {
      outbox.drain(board, announcements);
      problems.storage(board.id(), false);
    } catch (final IOException | RuntimeException failure) {
      problems.storage(board.id(), true);
    }
  }

  @EventListener
  public void failed(HookFailed event) {
    final String source = event.ticket() + "/" + event.hook() + "/" + event.version();
    final Notification alert = new Notification(Event.HOOK_FAILURE, "Stage hook failed",
        event.hook().getLabel(), event.board() + " · " + event.ticket()
        + ". Open Problems for details.", Optional.empty(), Optional.empty());
    try {
      queue.publish(event.board(), source, Optional.empty(), 0, List.of(alert));
    } catch (final IOException | RuntimeException failure) {
      problems.storage(event.board(), true);
    }
  }
}
