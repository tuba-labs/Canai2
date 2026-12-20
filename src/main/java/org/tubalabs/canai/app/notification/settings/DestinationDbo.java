package org.tubalabs.canai.app.notification.settings;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixRoute;

/** Private runtime settings. The route changes when the remote conversation changes. */
record DestinationDbo(String board, Destination destination, UUID route, UUID revision,
                      Access access, UUID problemSubscription, Optional<UUID> botConnection) {
  DestinationDbo {
    if (botConnection.isPresent() && (board.isEmpty() || !access.credential().isEmpty()
        || !("Discord".equals(destination.provider()) || "Slack".equals(destination.provider())))) {
      throw new IllegalArgumentException("Choose a bot connection on this board.");
    }
    if (MatrixAddress.PROVIDER.equals(destination.provider())) {
      MatrixRoute.parse(access).ifPresent(managed -> {
        if (!board.equals(managed.board())) {
          throw new IllegalArgumentException("Choose a Matrix session on this board.");
        }
      });
    }
  }

  Optional<UUID> matrixSession() {
    return MatrixAddress.PROVIDER.equals(destination.provider())
        ? MatrixRoute.parse(access).map(MatrixRoute::session) : Optional.empty();
  }
}
