package org.tubalabs.canai.app.notification.settings;

import java.io.IOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.View;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.matrix.MatrixDiscovery;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixReview;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixRoute;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixTrust;

@Service
@RequiredArgsConstructor
public final class MatrixDeviceSettings {
  private final NotificationSettings settings;
  private final MatrixSessions sessions;
  private final MatrixDiscovery discovery;

  public MatrixReview review(String board, View view) throws IOException {
    final MatrixRoute route = settings.matrixRoute(board, view.destination().id(), view.revision());
    return sessions.review(route, view.trustAllDevices());
  }

  public DeliveryFeedback refresh(String board, UUID destination, UUID revision) throws IOException {
    final MatrixRoute route = settings.matrixRoute(board, destination, revision);
    final DeliveryFeedback result = sessions.use(route, discovery::refresh);
    return switch (result) {
      case ENCRYPTED, PLAIN -> result;
      case NETWORK -> throw new IllegalArgumentException("Check Matrix connectivity and TLS, "
          + "then refresh devices.");
      case LIMIT -> throw new IllegalArgumentException("Matrix rate limit. Wait before refreshing.");
      default -> throw new IllegalArgumentException(result.getMessage());
    };
  }

  public void decide(String board, UUID destination, UUID revision, MatrixTrust decision)
      throws IOException {
    // Network I/O stays outside the settings lock. Revocation works offline.
    if (decision.verify() && refresh(board, destination, revision) != DeliveryFeedback.ENCRYPTED) {
      throw new IllegalArgumentException("Choose an encrypted room to verify devices.");
    }
    settings.trust(board, destination, revision, decision);
  }
}
