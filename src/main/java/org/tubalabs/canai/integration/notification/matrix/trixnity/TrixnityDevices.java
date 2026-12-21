package org.tubalabs.canai.integration.notification.matrix.trixnity;

import de.connect2x.trixnity.client.MatrixClient;
import java.io.IOException;
import java.util.function.BiFunction;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceProfile;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions;

/** Shared by JVM device refresh and delivery. Finish all client work inside the callback. */
@Service
@RequiredArgsConstructor
public final class TrixnityDevices {
  private final MatrixSessions sessions;
  private final TrixnityClients clients;

  public <T> T use(Access access, BiFunction<MatrixDeviceProfile, MatrixClient, T> operation)
      throws IOException {
    return sessions.encrypted(access, (profile, store) -> {
      final MatrixAddress address = profile.address();
      return clients.use(store, address.homeserver(), address.sender(), address.device(),
          profile.accessToken(), client -> operation.apply(profile, client));
    });
  }
}
