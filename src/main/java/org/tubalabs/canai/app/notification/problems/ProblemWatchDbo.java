package org.tubalabs.canai.app.notification.problems;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

record ProblemWatchDbo(UUID id, String board, UUID destination, UUID subscription) {
  static UUID key(String board, UUID destination) {
    return UUID.nameUUIDFromBytes((board + "/" + destination).getBytes(StandardCharsets.UTF_8));
  }
}
