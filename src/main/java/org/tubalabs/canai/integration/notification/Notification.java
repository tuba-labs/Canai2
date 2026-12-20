package org.tubalabs.canai.integration.notification;

import java.net.URI;
import java.util.Optional;

/** Provider-neutral content. Public messages contain only fields from the published article. */
public record Notification(Event event, String title, String status, String excerpt,
                           Optional<URI> article, Optional<URI> screenshot) {
  public enum Event {
    PUBLICATION, APPROVAL, REJECTION, RESUBMISSION, WITHDRAWAL, HOOK_FAILURE, TEST,
    NEEDS_INPUT, MANUAL_TEST, EXECUTION_FAILURE, TICKET_CLOSED, INVESTIGATION_ANSWER, BOARD_PROBLEM
  }
}
