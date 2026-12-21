package org.tubalabs.canai.app.notification;

import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.delivery.NotificationProblems;
import org.tubalabs.canai.app.report.ReportOutbox;
import org.tubalabs.canai.app.report.ReportPublished;

@Component
@RequiredArgsConstructor
public final class NotificationEvents {
  private final BlogAnnouncements announcements;
  private final ReportOutbox outbox;
  private final NotificationProblems problems;

  @EventListener
  void published(ReportPublished event) {
    try {
      // An older publication may still be waiting for replay after a restart.
      outbox.drain(event.board(), announcements);
    } catch (final IOException | RuntimeException failure) {
      problems.storage(event.board(), true);
    }
  }

  public void replay(BoardBaseDbo board) {
    try {
      outbox.drainDreams(board, announcements::finding);
      outbox.drain(board, announcements);
      problems.storage(board.id(), false);
    } catch (final IOException | RuntimeException failure) {
      problems.storage(board.id(), true);
    }
  }
}
