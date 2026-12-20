package org.tubalabs.canai.integration.notification.matrix.session;

import java.util.Map;
import java.util.Set;
import lombok.Builder;

@Builder(toBuilder = true)
record MatrixManualDbo(String homeserver, String sender, String device, String accessToken,
                       String passphrase, Map<String, Map<String, String>> trusted,
                       Set<String> plainRooms) {
  @Override
  public String toString() {
    return "[private Matrix device]";
  }
}
