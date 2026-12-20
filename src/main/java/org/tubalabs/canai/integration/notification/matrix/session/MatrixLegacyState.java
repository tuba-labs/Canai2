package org.tubalabs.canai.integration.notification.matrix.session;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;

@RequiredArgsConstructor
final class MatrixLegacyState {
  private final MatrixPrivateFiles files;
  private final Path state;
  private final Path pin;

  boolean present() throws IOException {
    return files.exists(pin) || files.exists(state.resolve("identity"))
        || !Files.notExists(state.resolve("crypto"), NOFOLLOW_LINKS)
        || files.exists(state.resolve("since"));
  }

  void check() throws IOException {
    final Path identity = state.resolve("identity");
    final Path database = state.resolve("crypto/matrix-sdk-crypto.sqlite3");
    if (!files.exists(identity) || !files.exists(database) || Files.size(database) == 0
        || !files.exists(state.resolve("owner"))) {
      throw new MatrixDeviceException(DeliveryFeedback.ENCRYPTION);
    }
    final String fingerprint = files.load(identity, String.class);
    if (!fingerprint.matches("[A-Za-z0-9+/]{43}")
        || files.exists(pin) && !fingerprint.equals(files.load(pin, String.class))) {
      throw new MatrixDeviceException(DeliveryFeedback.ENCRYPTION);
    }
    if (!files.exists(pin)) {
      files.save(pin, fingerprint);
    }
  }
}
