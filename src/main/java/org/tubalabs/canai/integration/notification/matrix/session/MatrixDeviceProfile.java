package org.tubalabs.canai.integration.notification.matrix.session;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;
import org.tubalabs.canai.integration.notification.matrix.trixnity.TrixnityStore;

/** Credentials and policy for this operation only. The client never owns a profile. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class MatrixDeviceProfile {
  private final MatrixAddress address;
  private final MatrixManualDbo row;
  private final MatrixRoomState rooms;
  private final MatrixDeviceFiles device;
  private final MatrixPrivateFiles files;
  private final Path state;

  public MatrixAddress address() {
    return address;
  }

  public String accessToken() {
    return row.accessToken();
  }

  public Map<String, Map<String, String>> trusted() {
    return row.trusted() == null ? Map.of() : row.trusted();
  }

  public boolean containsSecret(String value) {
    return value.contains(row.accessToken()) || row.passphrase() != null
        && !row.passphrase().isEmpty() && value.contains(row.passphrase());
  }

  public TrixnityStore checkpoint() throws IOException, GeneralSecurityException {
    return device.checkpoint();
  }

  public void inventory(MatrixInventoryDbo snapshot) throws IOException {
    files.save(rooms.inventory(address.room()), snapshot);
  }

  public Optional<String> attempt(UUID transaction) throws IOException {
    final Path path = state.resolve("attempt-" + transaction);
    return files.exists(path) ? Optional.of(files.load(path, String.class)) : Optional.empty();
  }

  public void attempting(UUID transaction, String type) throws IOException {
    files.save(state.resolve("attempt-" + transaction), type);
  }

  public void finished(UUID transaction) throws IOException {
    Files.deleteIfExists(state.resolve("attempt-" + transaction));
  }

  public void rateLimit(long until) throws IOException {
    files.save(state.resolve("retryAt"), until);
  }

  public boolean plainAllowed() {
    try {
      return row.plainRooms() != null && row.plainRooms().contains(address.room())
          && !rooms.encrypted(address.room());
    } catch (final IOException unavailable) {
      return false;
    }
  }

  public void rememberEncryption() {
    try {
      rooms.remember(address.room());
    } catch (final IOException unavailable) {
      throw new UncheckedIOException(unavailable);
    }
  }

  @Override
  public String toString() {
    return "[private Matrix profile]";
  }
}
