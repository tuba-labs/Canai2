package org.tubalabs.canai.integration.notification;

import java.net.URI;
import java.util.Optional;
import lombok.Builder;

/** Provider-neutral content. Public messages contain only fields from the published article. */
@Builder(toBuilder = true)
public record Notification(Event event, String title, String status, String excerpt,
                           Optional<URI> article, Optional<URI> screenshot,
                           Optional<BlogPost> post, boolean bodyReply) {
  public Notification(Event event, String title, String status, String excerpt,
      Optional<URI> article, Optional<URI> screenshot) {
    this(event, title, status, excerpt, article, screenshot, Optional.empty(), false);
  }

  public String headline() {
    return title.strip().replaceAll("\\s+", " ") + " · " + status;
  }

  /** Only standalone alerts use the entire excerpt for a Canai link. Keep markup out. */
  public Optional<String> canaiLink() {
    return article.isEmpty() && excerpt.matches("(?i)https?://[a-z0-9._~:/#%\\[\\]-]{1,1024}")
        ? Optional.of(excerpt) : Optional.empty();
  }

  public enum Event {
    DREAM_FINDING, PUBLICATION, APPROVAL, REJECTION, RESUBMISSION, WITHDRAWAL, HOOK_FAILURE, TEST,
    NEEDS_INPUT, MANUAL_TEST, EXECUTION_FAILURE, TICKET_CLOSED, INVESTIGATION_ANSWER, BOARD_PROBLEM
  }
}
