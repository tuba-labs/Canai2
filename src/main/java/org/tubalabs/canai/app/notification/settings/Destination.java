package org.tubalabs.canai.app.notification.settings;

import java.net.URI;
import java.util.Objects;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.integration.notification.Notification.Event;

/** Safe for display. The destination ID survives renames and per-board overrides. */
@Builder(toBuilder = true)
public record Destination(UUID id, String name, String provider, boolean enabled,
                          Subscriptions events, String canaiUrl) {
  public Destination {
    canaiUrl = baseUrl(Objects.requireNonNullElse(canaiUrl, "").strip());
  }

  public Destination(UUID id, String name, String provider, boolean enabled, Subscriptions events) {
    this(id, name, provider, enabled, events, "");
  }

  private static String baseUrl(String value) {
    if (value.isEmpty()) {
      return "";
    }
    final String error = "Use an HTTP or HTTPS Canai URL without credentials, query or fragment.";
    final URI uri;
    try {
      uri = URI.create(value);
    } catch (final IllegalArgumentException malformed) {
      throw new IllegalArgumentException(error);
    }
    if (value.length() > 512 || uri.getHost() == null || uri.getRawUserInfo() != null
        || uri.getRawQuery() != null || uri.getRawFragment() != null
        || uri.getPort() == 0 || uri.getPort() > 65535
        || !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
        || !uri.getRawPath().matches("(/[A-Za-z0-9._~-]+)*/?") || !uri.normalize().equals(uri)) {
      throw new IllegalArgumentException(error);
    }
    return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
  }

  @Builder(toBuilder = true)
  public record Subscriptions(boolean publication, boolean approval, boolean rejection,
                              boolean resubmission, boolean withdrawal, boolean hookFailure,
                              boolean needsInput, boolean manualTest, boolean executionFailure,
                              boolean ticketClosed, boolean investigationAnswer,
                              boolean boardProblem) {
    public Subscriptions(boolean publication, boolean approval, boolean rejection,
        boolean resubmission, boolean withdrawal, boolean hookFailure) {
      this(publication, approval, rejection, resubmission, withdrawal, hookFailure,
          false, false, false, false, false, false);
    }

    public boolean blogAnnouncements() {
      return publication || approval || rejection || resubmission || withdrawal;
    }

    public boolean includes(Event event) {
      return switch (event) {
        case PUBLICATION -> publication;
        case APPROVAL -> approval;
        case REJECTION -> rejection;
        case RESUBMISSION -> resubmission;
        case WITHDRAWAL -> withdrawal;
        case HOOK_FAILURE -> hookFailure;
        case NEEDS_INPUT -> needsInput;
        case MANUAL_TEST -> manualTest;
        case EXECUTION_FAILURE -> executionFailure;
        case TICKET_CLOSED -> ticketClosed;
        case INVESTIGATION_ANSWER -> investigationAnswer;
        case BOARD_PROBLEM -> boardProblem;
        case TEST -> true;
      };
    }
  }
}
