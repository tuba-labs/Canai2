package org.tubalabs.canai.app.notification;

import java.util.Optional;
import org.tubalabs.canai.app.notification.settings.Destination;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.integration.notification.Notification.Event;

/** Provider content is limited to fixed wording, board names, references and the optional link. */
public record OperationalAlert(Event event, String source, String subject, String description,
                               String path) {
  public Notification message(String board, String name, Destination destination) {
    final String hint = event == Event.HOOK_FAILURE
        ? "Open Problems for details." : "Open in Canai.";
    final String link = destination.canaiUrl().isEmpty() ? hint
        : destination.canaiUrl() + "/r/" + board + "/" + path;
    return new Notification(event, name + " · " + subject, description, link,
        Optional.empty(), Optional.empty());
  }
}
