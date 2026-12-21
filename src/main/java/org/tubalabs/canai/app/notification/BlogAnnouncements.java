package org.tubalabs.canai.app.notification;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.notification.delivery.NotificationQueue;
import org.tubalabs.canai.app.report.DreamPostDbo;
import org.tubalabs.canai.app.report.DreamPublished;
import org.tubalabs.canai.app.report.ReportOutbox;
import org.tubalabs.canai.app.report.ReportPublished;
import org.tubalabs.canai.app.report.ReportPublished.Type;
import org.tubalabs.canai.app.report.ReportSnapshot.Status;
import org.tubalabs.canai.app.report.site.BlogFormat;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;

@Component
@RequiredArgsConstructor
public final class BlogAnnouncements implements ReportOutbox.Sink {
  private final NotificationQueue queue;

  public void finding(DreamPublished event) throws IOException {
    final DreamPostDbo post = event.finding();
    final Notification message = new Notification(Event.DREAM_FINDING,
        "Dreaming · Accepted finding", post.metadata(), post.publicSummary().orElseThrow(),
        Optional.of(event.url()), Optional.empty());
    queue.publish(event.board(), "dream-" + post.id(), Optional.empty(), 1, List.of(message));
  }

  @Override
  public void accept(ReportPublished post) throws IOException {
    final List<Notification> messages = changes(post).stream()
        .map(event -> new Notification(event, post.title(), new BlogFormat().status(post.status()),
            post.excerpt(), Optional.of(post.articleUrl()), post.screenshot(), post.post(), false))
        .toList();
    if (!messages.isEmpty()) {
      queue.publish(post.board(), post.ticket().value(), Optional.of(post.ticket()),
          post.revision(), messages);
    }
  }

  /** One push can combine first publication or resubmission with a testing decision. */
  static List<Event> changes(ReportPublished post) {
    if (post.status() == Status.REVERT_PENDING || post.status() == Status.CORRECTION) {
      return List.of();
    }
    if (post.status() == Status.WITHDRAWN) {
      return post.previousStatus().filter(Status.WITHDRAWN::equals).isPresent()
          ? List.of() : List.of(Event.WITHDRAWAL);
    }
    final List<Event> changes = new ArrayList<>();
    if (post.type() == Type.PUBLISHED) {
      changes.add(Event.PUBLICATION);
    }
    final boolean newIteration = post.iteration() > post.previousIteration();
    if (newIteration && post.iteration() > 1) {
      changes.add(Event.RESUBMISSION);
    }
    if (approved(post.status())
        && (newIteration || post.previousStatus().filter(BlogAnnouncements::approved).isEmpty())) {
      changes.add(Event.APPROVAL);
    }
    if (post.status() == Status.REJECTED
        && (newIteration || post.previousStatus().filter(Status.REJECTED::equals).isEmpty())) {
      changes.add(Event.REJECTION);
    }
    return List.copyOf(changes);
  }

  private static boolean approved(Status status) {
    return status == Status.APPROVED || status == Status.READY || status == Status.ARCHIVED;
  }
}
