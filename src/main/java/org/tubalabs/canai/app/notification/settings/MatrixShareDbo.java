package org.tubalabs.canai.app.notification.settings;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixRoute;

/** A server administrator can lend one room to a specific, otherwise unconnected destination. */
record MatrixShareDbo(String board, UUID destination, UUID route, MatrixRoute sender) {
  boolean appliesTo(DestinationDbo row) {
    return !row.board().isEmpty() && row.board().equals(board)
        && row.destination().id().equals(destination) && row.route().equals(route)
        && MatrixAddress.PROVIDER.equals(row.destination().provider())
        && row.access().address().isEmpty() && row.access().credential().isEmpty()
        && sender != null && sender.session() != null && !board.equals(sender.board());
  }

  Access resolve(Access local) {
    return sender.access().toBuilder().trustAllDevices(local.trustAllDevices()).build();
  }

  // Changing the grant must invalidate old edit forms, queued messages and reply parents.
  UUID scope(UUID key) {
    return UUID.nameUUIDFromBytes((key + "/" + sender.access().address())
        .getBytes(StandardCharsets.UTF_8));
  }
}
