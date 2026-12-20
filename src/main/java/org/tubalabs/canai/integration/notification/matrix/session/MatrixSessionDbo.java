package org.tubalabs.canai.integration.notification.matrix.session;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.Builder;

@Builder(toBuilder = true)
record MatrixSessionDbo(String board, UUID id, UUID revision, String name,
                        String homeserver, String sender, String device, String accessToken,
                        String passphrase, Map<String, Map<String, String>> trusted,
                        Set<String> plainRooms) {
  @Override
  public String toString() {
    return "[private Matrix session]";
  }
}
