package org.tubalabs.canai.app.notification.settings;

import java.util.UUID;
import lombok.Builder;

@Builder(toBuilder = true)
record BotConnectionDbo(String board, UUID id, UUID revision, String provider, String name,
                        String identity, String token) {
  @Override
  public String toString() {
    return "[private bot connection]";
  }
}
