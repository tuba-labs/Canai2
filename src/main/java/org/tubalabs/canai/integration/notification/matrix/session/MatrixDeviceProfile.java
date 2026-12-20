package org.tubalabs.canai.integration.notification.matrix.session;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;

/** Credentials and policy for this operation only. The client never owns a profile. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class MatrixDeviceProfile {
  private final MatrixAddress address;
  private final MatrixManualDbo row;
  private final MatrixRoomState rooms;

  public MatrixAddress address() {
    return address;
  }

  public String accessToken() {
    return row.accessToken();
  }

  public Map<String, Map<String, String>> trusted() {
    return row.trusted() == null ? Map.of() : row.trusted();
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
