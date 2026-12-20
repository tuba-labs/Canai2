package org.tubalabs.canai.app.notification.settings;

import java.util.UUID;
import org.tubalabs.canai.integration.notification.Notification.Event;

/** Safe for display. The destination ID survives renames and per-board overrides. */
public record Destination(UUID id, String name, String provider, boolean enabled,
                          Subscriptions events) {
  public record Subscriptions(boolean publication, boolean approval, boolean rejection,
                              boolean resubmission, boolean withdrawal, boolean hookFailure) {
    public boolean includes(Event event) {
      return switch (event) {
        case PUBLICATION -> publication;
        case APPROVAL -> approval;
        case REJECTION -> rejection;
        case RESUBMISSION -> resubmission;
        case WITHDRAWAL -> withdrawal;
        case HOOK_FAILURE -> hookFailure;
        case TEST -> true;
      };
    }
  }
}
