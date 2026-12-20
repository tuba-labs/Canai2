package org.tubalabs.canai.integration.notification;

import java.net.URI;
import java.util.Optional;

/** Provider-neutral content. Public messages contain only fields from the published article. */
public record Notification(Event event, String title, String status, String excerpt,
                           Optional<URI> article, Optional<URI> screenshot) {
  /** Only standalone alerts use the entire excerpt for a Canai link. Keep markup out. */
  public Optional<String> canaiLink() {
    return article.isEmpty() && excerpt.matches("(?i)https?://[a-z0-9._~:/#%\\[\\]-]{1,1024}")
        ? Optional.of(excerpt) : Optional.empty();
  }

  public enum Event {
    PUBLICATION, APPROVAL, REJECTION, RESUBMISSION, WITHDRAWAL, HOOK_FAILURE, TEST,
    NEEDS_INPUT, MANUAL_TEST, EXECUTION_FAILURE, TICKET_CLOSED, INVESTIGATION_ANSWER, BOARD_PROBLEM
  }
}
